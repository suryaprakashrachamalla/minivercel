package com.minivercel.webhook;

import com.minivercel.common.ApiException;
import com.minivercel.webhook.WebhookService.WebhookResult;

import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public endpoint: GitHub cannot send a JWT. The HMAC signature is the authentication, which
 * is why the body is taken as raw bytes; re-serialized JSON would not match the signature.
 */
@RestController
@Tag(name = "Webhooks")
public class GithubWebhookController {

	private static final int MAX_BODY_BYTES = 5 * 1024 * 1024;

	private final WebhookService webhookService;

	public GithubWebhookController(WebhookService webhookService) {
		this.webhookService = webhookService;
	}

	@PostMapping("/api/webhooks/github")
	WebhookResult receive(@RequestHeader(name = "X-GitHub-Event", required = false) String event,
			@RequestHeader(name = "X-GitHub-Delivery", required = false) String deliveryId,
			@RequestHeader(name = "X-Hub-Signature-256", required = false) String signature,
			@RequestBody byte[] body) {
		if (body.length > MAX_BODY_BYTES) {
			throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "Webhook body too large");
		}
		return webhookService.handle(event, deliveryId, signature, body);
	}

}
