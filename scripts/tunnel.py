#!/usr/bin/env python3
"""Expose MiniVercel to the internet so GitHub webhooks can reach it (auto-deploy on push).

    python scripts/tunnel.py

Needs cloudflared (https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/downloads/)
and the full stack running. It starts a free Cloudflare quick tunnel to http://localhost:8088,
writes the tunnel's https URL into .env as PUBLIC_URL, and restarts the api and worker so they
pick it up. Press Ctrl+C to close the tunnel.

While it runs, your dashboard is reachable by anyone who knows the random tunnel URL.
Quick-tunnel URLs change every time, so webhooks registered under an old URL stop working;
re-import the project (or use a named Cloudflare tunnel with a fixed hostname) after a restart.

Projects get a webhook when they are imported while GitHub is connected AND PUBLIC_URL is set.
"""
import pathlib
import re
import shutil
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
ENV = ROOT / ".env"


def set_public_url(url):
    text = ENV.read_text(encoding="utf-8")
    if re.search(r"^PUBLIC_URL=.*$", text, flags=re.M):
        text = re.sub(r"^PUBLIC_URL=.*$", f"PUBLIC_URL={url}", text, flags=re.M)
    else:
        text = text.rstrip("\n") + f"\nPUBLIC_URL={url}\n"
    ENV.write_text(text, encoding="utf-8")


def main():
    cloudflared = shutil.which("cloudflared")
    if not cloudflared:
        sys.exit("cloudflared is not installed or not on PATH")
    if not ENV.exists():
        sys.exit(".env not found; copy .env.example first")

    # Nginx only routes the dashboard and /api for Host "localhost" (DASHBOARD_HOST); any other
    # Host is treated as a deployed site. So the tunnel must present requests as "localhost".
    process = subprocess.Popen(
        [cloudflared, "tunnel", "--url", "http://localhost:8088", "--http-host-header", "localhost"],
        stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace")
    url = None
    try:
        for line in process.stdout:
            match = re.search(r"https://[a-z0-9-]+\.trycloudflare\.com", line)
            if match and not url:
                url = match.group(0)
                set_public_url(url)
                print(f"Tunnel: {url}  (PUBLIC_URL updated in .env)")
                subprocess.run(["docker", "compose", "--profile", "app", "up", "-d", "api", "worker"],
                               cwd=ROOT, check=False)
                print(f"Webhook endpoint: {url}/api/webhooks/github")
                print("Import projects now (with GitHub connected) to get auto-deploy. Ctrl+C to stop.")
        process.wait()
    except KeyboardInterrupt:
        process.terminate()
    finally:
        if url:
            set_public_url("")
            print("Tunnel closed; PUBLIC_URL cleared. Run 'docker compose --profile app up -d' to apply.")


if __name__ == "__main__":
    main()
