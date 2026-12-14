package org.fiware.iam;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import io.micronaut.http.HttpMethod;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MediaType;
import io.micronaut.http.MutableHttpRequest;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.http.client.exceptions.HttpClientResponseException;
import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.runtime.server.EmbeddedServer;
import jakarta.inject.Inject;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import org.fiware.iam.exception.Problem;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;

/**
 * Base of the HTTP controller ITs: error statuses come back as responses, plus request and problem+json helpers.
 * Requests under {@link #MANAGEMENT_PATH} go to the management port, all others to the TSR port.
 */
public abstract class ControllerTestBase extends PostgresTestBase {

	/** Path prefix of the management API. */
	protected static final String MANAGEMENT_PATH = "/schema";

	@Inject
	@Client("/")
	protected HttpClient client;

	@Inject
	protected EmbeddedServer server;

	protected HttpClient managementClient;

	// Same host as the TSR client, so both listeners see the same Host name.
	@BeforeAll
	void createManagementClient() throws MalformedURLException {
		managementClient = HttpClient.create(new URL(server.getScheme(), server.getHost(), managementPort, "/"));
	}

	@AfterAll
	void closeManagementClient() {
		managementClient.close();
	}

	@Inject
	protected JsonMapper jsonMapper;

	/** Management API request body; {@code schema} and each {@code metadata} are JSON texts. */
	protected static String schemaRequest(String schema, String... metadata) {
		return metadata.length == 0
				? "{\"schema\":" + schema + "}"
				: "{\"schema\":" + schema + ",\"metadata\":[" + String.join(",", metadata) + "]}";
	}

	/** Sends a JSON request; {@code body} may be null. */
	protected HttpResponse<String> send(HttpMethod method, String path, String body) {
		MutableHttpRequest<String> request = HttpRequest.<String>create(method, path)
				.contentType(MediaType.APPLICATION_JSON_TYPE);
		if (body != null) {
			request.body(body);
		}
		return exchange(request);
	}

	/** Exchanges a request with the listener serving its path, returning 4xx/5xx responses instead of throwing. */
	protected HttpResponse<String> exchange(HttpRequest<String> request) {
		return exchange(request.getPath().startsWith(MANAGEMENT_PATH) ? managementClient : client, request);
	}

	/** Exchanges a request with the given client, returning 4xx/5xx responses instead of throwing. */
	protected HttpResponse<String> exchange(HttpClient target, HttpRequest<String> request) {
		try {
			return target.toBlocking().exchange(request, String.class);
		} catch (HttpClientResponseException e) {
			MutableHttpResponse<String> response = HttpResponse.status(e.getResponse().getStatus());
			e.getResponse().getHeaders().forEachValue(response::header);
			return response.body(e.getResponse().getBody(String.class).orElse(null));
		}
	}

	/** Asserts an RFC 7807 problem with the expected status and a non-blank detail. */
	protected Problem assertProblemDetails(HttpResponse<String> response, HttpStatus expected) throws IOException {
		assertEquals(expected, response.getStatus(), response.body());
		assertEquals(MediaType.APPLICATION_JSON_PROBLEM_TYPE, response.getContentType().orElseThrow());
		Problem problem = jsonMapper.readValue(response.body(), Problem.class);
		assertEquals(Problem.ABOUT_BLANK, problem.type());
		assertEquals(expected.getCode(), problem.status());
		assertEquals(expected.getReason(), problem.title());
		assertFalse(problem.detail() == null || problem.detail().isBlank());
		return problem;
	}

	/** Parses a response body with the application's exact-number JSON mapper. */
	protected JsonNode json(HttpResponse<String> response) throws IOException {
		return json(response.body());
	}

	/** Parses JSON text with the application's exact-number JSON mapper. */
	protected JsonNode json(String body) throws IOException {
		return jsonMapper.readValue(body, JsonNode.class);
	}
}
