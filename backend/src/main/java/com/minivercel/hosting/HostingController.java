package com.minivercel.hosting;

import io.swagger.v3.oas.annotations.Hidden;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Called by Nginx (auth_request) before it serves any deployment file: "which artifact answers
 * this hostname?". Nginx then serves the files itself from that artifact's directory.
 *
 * Not routed publicly by Nginx. It only ever returns an opaque artifact id for a hostname
 * that is already public, so it needs no credentials.
 */
@RestController
@Hidden
public class HostingController {

	public static final String ARTIFACT_HEADER = "X-Artifact-Key";

	private final HostingService hostingService;

	public HostingController(HostingService hostingService) {
		this.hostingService = hostingService;
	}

	@GetMapping("/internal/hosting/resolve")
	ResponseEntity<Void> resolve(@RequestHeader(name = "X-Site-Host", required = false) String host) {
		return hostingService.resolveArtifact(host)
			.map(key -> ResponseEntity.noContent().header(ARTIFACT_HEADER, key).<Void>build())
			// auth_request only understands 2xx / 401 / 403; Nginx turns this 403 into a 404 page.
			.orElseGet(() -> ResponseEntity.status(HttpStatus.FORBIDDEN).build());
	}

}
