package com.minivercel.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import com.minivercel.support.IntegrationTest;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Server-Sent Events: the current status first (so the page can show it at once), then the
 * stored log in order; for a finished deployment the stream then ends by itself.
 */
class LogStreamIntegrationTest extends IntegrationTest {

	private String stream(TestUser user, UUID deploymentId, String lastEventId) throws Exception {
		var request = get("/api/deployments/" + deploymentId + "/logs/stream").header("Authorization",
				user.bearer());
		if (lastEventId != null) {
			request.header("Last-Event-ID", lastEventId);
		}
		MvcResult started = mvc.perform(request).andExpect(request().asyncStarted()).andReturn();
		return mvc.perform(asyncDispatch(started)).andExpect(status().isOk()).andReturn().getResponse()
			.getContentAsString();
	}

	@Test
	void finishedDeploymentSendsItsStatusThenReplaysItsLog() throws Exception {
		TestUser user = register();
		UUID deploymentId = deployNow(user, id(createProject(user)));

		String body = stream(user, deploymentId, null);

		assertThat(body).startsWith("event:status\ndata:READY");
		assertThat(body).contains("event:log", "id:1", "Detected framework: static site (no build)",
				"Deployment ready");
		assertThat(body.indexOf("Detected framework")).isLessThan(body.indexOf("Deployment ready"));
	}

	@Test
	void reconnectingWithLastEventIdSkipsLinesAlreadySeen() throws Exception {
		TestUser user = register();
		UUID deploymentId = deployNow(user, id(createProject(user)));

		String body = stream(user, deploymentId, "2");

		assertThat(body).doesNotContain("id:1\n", "id:2\n").contains("id:3");
	}

	@Test
	void anotherUserCannotStreamTheLog() throws Exception {
		TestUser owner = register();
		UUID deploymentId = deployNow(owner, id(createProject(owner)));

		mvc.perform(get("/api/deployments/" + deploymentId + "/logs/stream").header("Authorization",
				register().bearer()))
			.andExpect(status().isNotFound());
	}

}
