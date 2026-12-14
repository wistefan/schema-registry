package org.fiware.iam.management;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.micronaut.http.HttpHeaders;
import io.micronaut.http.HttpMethod;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MediaType;
import io.micronaut.http.MutableHttpRequest;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.fiware.iam.ControllerTestBase;
import org.fiware.iam.exception.Problem;
import org.fiware.iam.persistence.SchemaRepository;
import org.fiware.iam.tsr.TsrUrls;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

@MicronautTest(transactional = false)
class SchemaManagementControllerIT extends ControllerTestBase {

	private static final String SCHEMA = "{\"type\":\"object\",\"title\":\"Existing\"}";
	private static final String OTHER_SCHEMA = "{\"type\":\"object\",\"title\":\"Other\"}";
	private static final String METADATA = "{\"note\":\"existing\"}";
	private static final String OTHER_METADATA = "{\"note\":\"other\"}";
	private static final String UNKNOWN_SCHEMA_ID = "zUnknown";
	private static final String UNKNOWN_HEX_ID = "0x" + "0".repeat(64);
	private static final String INVALID_ID = "not-an-id";
	private static final String MALFORMED_HOST = "bad host";

	// Placeholders in error-matrix paths, replaced by the IDs of the schema created before each test.
	private static final String SCHEMA_ID = "{schemaId}";
	private static final String REVISION_ID = "{revisionId}";
	private static final String METADATA_ID = "{metadataId}";
	private static final String SCHEMA_PATH = "/schema/" + SCHEMA_ID;
	private static final String METADATA_PATH = SCHEMA_PATH + "/revisions/" + REVISION_ID + "/metadata";

	private static final String BIG_INTEGER = "9223372036854775807";
	private static final String LONG_DECIMAL = "1.234567890123456789012345";
	// Mirror api/schema-management.yaml (SchemaRequest.metadata maxItems) and micronaut.server.max-request-size.
	private static final int MAX_METADATA_ITEMS = 100;
	private static final int MAX_REQUEST_BYTES = 1024 * 1024;

	@Inject
	SchemaRepository schemaRepository;

	private JsonNode existing;

	@BeforeEach
	void createExistingSchema() throws IOException {
		schemaRepository.deleteAll();
		HttpResponse<String> response = send(HttpMethod.POST, "/schema", schemaRequest(SCHEMA, METADATA));
		assertEquals(HttpStatus.CREATED, response.getStatus());
		existing = json(response);
	}

	@Test
	void createReturnsIdsAndTsrLocation() throws IOException {
		HttpResponse<String> response = send(HttpMethod.POST, "/schema", schemaRequest(OTHER_SCHEMA));

		assertEquals(HttpStatus.CREATED, response.getStatus());
		JsonNode created = json(response);
		String schemaId = created.get("schemaId").getStringValue();
		assertTrue(schemaId.startsWith("z"));
		assertTrue(created.get("schemaRevisionId").getStringValue().startsWith("0x"));
		assertEquals(0, created.get("metadataIds").size());
		String location = response.getHeaders().get(HttpHeaders.LOCATION);
		// The request went to the management port; the Location must name the TSR port.
		assertEquals(server.getURL() + TsrUrls.API_PATH + "/schemas/" + schemaId, location);
	}

	@Test
	void managementApiIsNotServedOnTsrPort() {
		HttpRequest<String> request = HttpRequest.POST(MANAGEMENT_PATH, schemaRequest(OTHER_SCHEMA))
				.contentType(MediaType.APPLICATION_JSON_TYPE);

		assertEquals(HttpStatus.NOT_FOUND, exchange(client, request).getStatus());
		assertEquals(1, schemaRepository.count());
	}

	@Test
	void tsrApiIsNotServedOnManagementPort() {
		HttpRequest<String> request = HttpRequest.GET(TsrUrls.API_PATH + "/schemas");

		assertEquals(HttpStatus.NOT_FOUND, exchange(managementClient, request).getStatus());
	}

	@Test
	void createWithMalformedHostIsRejectedBeforeStoring() throws IOException {
		MutableHttpRequest<String> request = HttpRequest.POST("/schema", schemaRequest(OTHER_SCHEMA))
				.contentType(MediaType.APPLICATION_JSON_TYPE)
				.header(HttpHeaders.HOST, MALFORMED_HOST);

		HttpResponse<String> response = exchange(request);

		assertEquals(HttpStatus.BAD_REQUEST, response.getStatus());
		String detail = jsonMapper.readValue(response.body(), Problem.class).detail();
		assertTrue(detail.contains(MALFORMED_HOST), detail);
		assertEquals(1, schemaRepository.count());
	}

	@Test
	void updateAddsRevisionToSameSchema() throws IOException {
		HttpResponse<String> response = send(HttpMethod.PUT, resolve(SCHEMA_PATH),
				schemaRequest(OTHER_SCHEMA, OTHER_METADATA));

		assertEquals(HttpStatus.OK, response.getStatus());
		JsonNode updated = json(response);
		assertEquals(id("schemaId"), updated.get("schemaId").getStringValue());
		assertNotEquals(id("schemaRevisionId"), updated.get("schemaRevisionId").getStringValue());
		assertEquals(1, updated.get("metadataIds").size());
	}

	@Test
	void metadataCanBeAddedAndDeleted() throws IOException {
		HttpResponse<String> added = send(HttpMethod.POST, resolve(METADATA_PATH), OTHER_METADATA);
		assertEquals(HttpStatus.CREATED, added.getStatus());
		String metadataId = json(added).get("metadataId").getStringValue();
		assertNotEquals(firstMetadataId(), metadataId);

		HttpResponse<String> deleted = send(HttpMethod.DELETE, resolve(METADATA_PATH) + "/" + metadataId, null);
		assertEquals(HttpStatus.NO_CONTENT, deleted.getStatus());
		assertEquals(HttpStatus.NOT_FOUND,
				send(HttpMethod.DELETE, resolve(METADATA_PATH) + "/" + metadataId, null).getStatus());
	}

	@Test
	void deleteRemovesSchema() {
		assertEquals(HttpStatus.NO_CONTENT, send(HttpMethod.DELETE, resolve(SCHEMA_PATH), null).getStatus());
		assertFalse(schemaRepository.existsById(id("schemaId")));
	}

	@ParameterizedTest
	@ValueSource(strings = {BIG_INTEGER, LONG_DECIMAL})
	void exactNumbersAreAccepted(String number) {
		String document = "{\"value\":" + number + "}";
		assertEquals(HttpStatus.CREATED,
				send(HttpMethod.POST, "/schema", schemaRequest(document, document)).getStatus());
	}

	@ParameterizedTest(name = "{0} {1} -> {3}")
	@MethodSource("errorCases")
	void errorsAreProblemDetails(HttpMethod method, String path, String body, HttpStatus expected) throws IOException {
		assertProblemDetails(send(method, resolve(path), body), expected);
	}

	static Stream<Arguments> errorCases() {
		Stream<Arguments> fixed = Stream.of(
				// 400: malformed IDs, unreadable or incomplete bodies, unusable documents
				Arguments.of(HttpMethod.PUT, "/schema/" + INVALID_ID, schemaRequest(OTHER_SCHEMA),
						HttpStatus.BAD_REQUEST),
				Arguments.of(HttpMethod.DELETE, "/schema/" + INVALID_ID, null, HttpStatus.BAD_REQUEST),
				Arguments.of(HttpMethod.POST, SCHEMA_PATH + "/revisions/" + INVALID_ID + "/metadata", OTHER_METADATA,
						HttpStatus.BAD_REQUEST),
				Arguments.of(HttpMethod.DELETE, METADATA_PATH + "/" + INVALID_ID, null, HttpStatus.BAD_REQUEST),
				Arguments.of(HttpMethod.POST, "/schema", "{\"schema\":", HttpStatus.BAD_REQUEST),
				Arguments.of(HttpMethod.POST, "/schema", "{}", HttpStatus.BAD_REQUEST),
				Arguments.of(HttpMethod.POST, "/schema", "{\"schema\":{}}", HttpStatus.BAD_REQUEST),
				Arguments.of(HttpMethod.POST, "/schema", "{\"schema\":[]}", HttpStatus.BAD_REQUEST),
				Arguments.of(HttpMethod.POST, METADATA_PATH, "[]", HttpStatus.BAD_REQUEST),
				Arguments.of(HttpMethod.POST, "/schema", schemaRequest(OTHER_SCHEMA, distinctMetadata(MAX_METADATA_ITEMS + 1)),
						HttpStatus.BAD_REQUEST),
				// 413: body above the request size limit
				Arguments.of(HttpMethod.POST, "/schema", schemaRequest(oversizedDocument()),
						HttpStatus.REQUEST_ENTITY_TOO_LARGE),
				// 404: unknown parents
				Arguments.of(HttpMethod.PUT, "/schema/" + UNKNOWN_SCHEMA_ID, schemaRequest(OTHER_SCHEMA),
						HttpStatus.NOT_FOUND),
				Arguments.of(HttpMethod.DELETE, "/schema/" + UNKNOWN_SCHEMA_ID, null, HttpStatus.NOT_FOUND),
				Arguments.of(HttpMethod.POST, SCHEMA_PATH + "/revisions/" + UNKNOWN_HEX_ID + "/metadata",
						OTHER_METADATA, HttpStatus.NOT_FOUND),
				Arguments.of(HttpMethod.DELETE, METADATA_PATH + "/" + UNKNOWN_HEX_ID, null, HttpStatus.NOT_FOUND),
				Arguments.of(HttpMethod.DELETE, SCHEMA_PATH + "/revisions/" + UNKNOWN_HEX_ID + "/metadata/" + METADATA_ID,
						null, HttpStatus.NOT_FOUND),
				// 409: content that already exists
				Arguments.of(HttpMethod.POST, "/schema", schemaRequest(SCHEMA), HttpStatus.CONFLICT),
				Arguments.of(HttpMethod.PUT, SCHEMA_PATH, schemaRequest(SCHEMA), HttpStatus.CONFLICT),
				Arguments.of(HttpMethod.POST, METADATA_PATH, METADATA, HttpStatus.CONFLICT));
		return Stream.concat(fixed, unstorableValueCases());
	}

	// Values Postgres jsonb cannot hold, each placed in a schema, in request metadata and in added metadata.
	private static Stream<Arguments> unstorableValueCases() {
		return Stream.of("1e400", "-1e400", "1e-20000", "\"\\u0000\"", "\"\\ud800\"")
				.map(value -> "{\"value\":" + value + "}")
				.flatMap(document -> Stream.of(
						Arguments.of(HttpMethod.POST, "/schema", schemaRequest(document), HttpStatus.BAD_REQUEST),
						Arguments.of(HttpMethod.POST, "/schema", schemaRequest(OTHER_SCHEMA, document),
								HttpStatus.BAD_REQUEST),
						Arguments.of(HttpMethod.POST, METADATA_PATH, document, HttpStatus.BAD_REQUEST)));
	}

	private static String[] distinctMetadata(int count) {
		return IntStream.range(0, count).mapToObj(i -> "{\"index\":" + i + "}").toArray(String[]::new);
	}

	private static String oversizedDocument() {
		return "{\"description\":\"" + "x".repeat(MAX_REQUEST_BYTES) + "\"}";
	}

	private String resolve(String path) {
		return path.replace(SCHEMA_ID, id("schemaId"))
				.replace(REVISION_ID, id("schemaRevisionId"))
				.replace(METADATA_ID, firstMetadataId());
	}

	private String id(String field) {
		return existing.get(field).getStringValue();
	}

	private String firstMetadataId() {
		return existing.get("metadataIds").get(0).getStringValue();
	}
}
