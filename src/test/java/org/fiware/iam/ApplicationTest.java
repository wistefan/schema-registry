package org.fiware.iam;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.runtime.EmbeddedApplication;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

@MicronautTest
class ApplicationTest extends PostgresTestBase {

	private static final String HEALTH_PATH = "/health";

	@Inject
	EmbeddedApplication<?> application;

	@Inject
	@Client("/")
	HttpClient client;

	@Test
	void contextStarts() {
		assertTrue(application.isRunning());
	}

	@Test
	void healthEndpointReturnsOk() {
		HttpResponse<String> response = client.toBlocking().exchange(HEALTH_PATH, String.class);
		assertEquals(HttpStatus.OK, response.status());
	}
}
