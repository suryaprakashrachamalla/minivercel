#!/usr/bin/env python3
"""End-to-end acceptance test against a running MiniVercel stack.

    docker compose --profile app up -d --build
    python scripts/e2e.py [owner/repo ...]

For each public repository: register a throwaway user, import the repository, click Deploy,
follow the live build log over Server-Sent Events, then fetch the deployment URL and check
that it serves the built site. A second deployment of the first repository is rolled back to
check that the production URL switches without a rebuild.

Standard library only. BASE (environment) defaults to http://localhost:8088, the Nginx edge.
"""
import json
import os
import random
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

BASE = os.environ.get("BASE", "http://localhost:8088").rstrip("/")
REPOS = sys.argv[1:] or ["mdn/beginner-html-site", "mdn/todo-react"]


def fail(message):
    print(f"FAIL: {message}", file=sys.stderr)
    sys.exit(1)


def call(method, path, token=None, body=None, timeout=60):
    data = json.dumps(body).encode() if body is not None else None
    request = urllib.request.Request(BASE + path, data=data, method=method)
    request.add_header("Content-Type", "application/json")
    if token:
        request.add_header("Authorization", f"Bearer {token}")
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            raw = response.read()
            return response.status, (json.loads(raw) if raw else None)
    except urllib.error.HTTPError as error:
        raw = error.read()
        try:
            return error.code, json.loads(raw)
        except ValueError:
            return error.code, raw.decode(errors="replace")


def stream_logs(token, deployment_id):
    """Prints the live build log until the server closes the stream (final status)."""
    request = urllib.request.Request(f"{BASE}/api/deployments/{deployment_id}/logs/stream")
    request.add_header("Authorization", f"Bearer {token}")
    request.add_header("Accept", "text/event-stream")
    event = None
    with urllib.request.urlopen(request, timeout=900) as response:
        for raw in response:
            line = raw.decode("utf-8", errors="replace").rstrip("\r\n")
            if line.startswith("event:"):
                event = line[6:].strip()
            elif line.startswith("data:"):
                data = line[5:]
                if event == "log":
                    print("  |", json.loads(data).get("message", ""))
                elif event == "status":
                    print("  > status", data.strip())


def fetch(url, path="/"):
    """GETs a deployment URL. *.localhost names are sent to 127.0.0.1 with the right Host header,
    because browsers resolve them on their own but many OS resolvers (Windows) do not."""
    parts = urllib.parse.urlsplit(url)
    target, headers = url.rstrip("/") + path, {}
    if parts.hostname and parts.hostname.endswith(".localhost"):
        port = f":{parts.port}" if parts.port else ""
        target = f"{parts.scheme}://127.0.0.1{port}{path}"
        headers["Host"] = parts.netloc
    try:
        with urllib.request.urlopen(urllib.request.Request(target, headers=headers), timeout=30) as response:
            return response.status, response.read().decode("utf-8", errors="replace")
    except urllib.error.HTTPError as error:
        return error.code, ""


def deploy_and_wait(token, project_id):
    status, deployment = call("POST", f"/api/projects/{project_id}/deploy", token)
    if status != 202:
        fail(f"deploy returned {status}: {deployment}")
    print(f"Queued deployment {deployment['id']}; streaming logs")
    stream_logs(token, deployment["id"])
    _, final = call("GET", f"/api/deployments/{deployment['id']}", token)
    if final["status"] != "READY":
        fail(f"deployment finished as {final['status']}: {final.get('errorMessage')}")
    return final


def check_site(url):
    code, body = fetch(url)
    if code != 200 or "<html" not in body.lower():
        fail(f"{url} returned {code}")
    # Single-page-app fallback: an unknown path still serves index.html.
    code, _ = fetch(url, "/some/client/route")
    if code != 200:
        fail(f"{url}/some/client/route returned {code}, expected the SPA fallback")
    return body


def main():
    email = f"e2e-{int(time.time())}-{random.randint(0, 99999)}@example.com"
    status, auth = call("POST", "/api/auth/register",
                        body={"email": email, "password": "E2e-password-123", "displayName": "E2E"})
    if status != 201:
        fail(f"register returned {status}: {auth}")
    token = auth["accessToken"]
    print(f"Registered {email}")

    first = None
    for repo in REPOS:
        name = f"e2e-{repo.replace('/', '-')}-{random.randint(0, 9999)}"
        status, project = call("POST", "/api/projects", token, {"name": name, "repoFullName": repo})
        if status != 201:
            fail(f"import {repo} returned {status}: {project}")
        print(f"Imported {repo} as {project['slug']} (framework {project['framework']})")

        deployment = deploy_and_wait(token, project["id"])
        check_site(deployment["url"])
        _, project = call("GET", f"/api/projects/{project['id']}", token)
        check_site(project["productionUrl"])
        print(f"OK  {repo}\n    deployment {deployment['url']}\n    production {project['productionUrl']}"
              f"\n    built in {deployment['durationMs']} ms")
        first = first or (project, deployment)

    # Rollback: deploy the first project again, then promote the original deployment back.
    project, original = first
    print(f"Redeploying {project['repoFullName']} to test rollback")
    second = deploy_and_wait(token, project["id"])
    _, current = call("GET", f"/api/projects/{project['id']}", token)
    if current["productionDeploymentId"] != second["id"]:
        fail("the new deployment did not become production")
    status, body = call("POST", f"/api/deployments/{original['id']}/rollback", token)
    if status != 200:
        fail(f"rollback returned {status}: {body}")
    _, current = call("GET", f"/api/projects/{project['id']}", token)
    if current["productionDeploymentId"] != original["id"]:
        fail("rollback did not move production back")
    check_site(current["productionUrl"])
    print("OK  rollback moved production back to the first deployment")

    # Another user must not see this project.
    _, other = call("POST", "/api/auth/register",
                    body={"email": "x" + email, "password": "E2e-password-123", "displayName": "Other"})
    status, _ = call("GET", f"/api/projects/{project['id']}", other["accessToken"])
    if status != 404:
        fail(f"another user's project returned {status}, expected 404")
    print("OK  another user gets 404 for this project")

    print("All end-to-end checks passed")


if __name__ == "__main__":
    main()
