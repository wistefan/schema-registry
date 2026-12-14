package org.fiware.iam.tsr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.micronaut.http.HttpHeaders;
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
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import org.fiware.iam.PostgresTestBase;
import org.fiware.iam.exception.Problem;
import org.fiware.iam.persistence.SchemaRepository;
import org.fiware.iam.service.IdGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

@MicronautTest(transactional = false)
class TrustedSchemasRegistryControllerIT extends PostgresTestBase {

	private static final String SCHEMAS = TsrUrls.API_PATH + "/schemas";
	private static final MediaType APPLICATION_LD_JSON = MediaType.of("application/ld+json");
	private static final String SHA_256 = "SHA-256";

	// Placeholders in paths, replaced by the IDs of the data created before each test.
	private static final String SCHEMA_ID = "{schemaId}";
	private static final String REVISION_ID = "{revisionId}";
	private static final String SCHEMA_PATH = SCHEMAS + "/" + SCHEMA_ID;
	private static final String REVISION_PATH = SCHEMA_PATH + "/revisions/" + REVISION_ID;
	private static final String METADATA_PATH = REVISION_PATH + "/metadata";
	private static final String INVALID_ID = "not-an-id";
	private static final String UNKNOWN_SCHEMA_ID = "zUnknown";
	private static final String UNKNOWN_HEX_ID = "0x" + "0".repeat(64);

	// Integers a double cannot hold exactly; they must come back as sent.
	private static final List<String> EXACT_INTEGERS = List.of(
			"9007199254740993", "9223372036854775807", "-9223372036854775808");
	private static final String NUMBERS = "{\"safe\":9007199254740991,\"exact\":[" + String.join(",", EXACT_INTEGERS)
			+ "],\"huge\":1e300,\"decimals\":[0.1,123.456,1E-7,1.234567890123456789012345]}";
	private static final String FIRST_SCHEMA = "{\"$schema\":\"https://json-schema.org/draft/2020-12/schema\","
			+ "\"title\":\"Precision\",\"type\":\"object\",\"properties\":{\"nested\":{\"type\":\"object\","
			+ "\"properties\":{\"deep\":{\"const\":{\"z\":[1,{\"a\":2}]}}}}},\"examples\":[" + NUMBERS + "]}";
	private static final String SECOND_SCHEMA = "{\"title\":\"Precision v2\",\"type\":\"object\",\"examples\":["
			+ NUMBERS + "]}";
	private static final String FIRST_METADATA = "{\"@context\":\"https://www.w3.org/ns/credentials/v2\","
			+ "\"numbers\":" + NUMBERS + "}";
	private static final String SECOND_METADATA = "{\"note\":\"second\",\"nested\":{\"level\":{\"value\":-0.5}}}";
	private static final String OTHER_SCHEMA_TEMPLATE = "{\"type\":\"object\",\"title\":\"Other %d\"}";

	private static final int OTHER_SCHEMAS = 4;
	private static final int SMALL_PAGE_SIZE = 2;
	private static final int DEFAULT_PAGE_SIZE = 10;

	@Inject
	@Client("/")
	HttpClient client;

	@Inject
	SchemaRepository schemaRepository;

	@Inject
	IdGenerator idGenerator;

	@Inject
	JsonMapper jsonMapper;

	private String baseUrl;
	private String schemaId;
	private String firstRevisionId;
	private String secondRevisionId;
	private List<String> firstRevisionMetadataIds;

	@BeforeEach
	void createSchemaWithTwoRevisions() throws IOException {
		schemaRepository.deleteAll();
		HttpResponse<String> response = send(HttpMethod.POST, "/schema",
				schemaRequest(FIRST_SCHEMA, FIRST_METADATA, SECOND_METADATA), HttpStatus.CREATED);
		JsonNode created = json(response);
		schemaId = created.get("schemaId").getStringValue();
		// The origin the server derives from the test client's Host header.
		baseUrl = response.getHeaders().get(HttpHeaders.LOCATION).replace(SCHEMAS + "/" + schemaId, "");
		firstRevisionId = created.get("schemaRevisionId").getStringValue();
		firstRevisionMetadataIds = strings(created.get("metadataIds"));
		JsonNode updated = json(send(HttpMethod.PUT, "/schema/" + schemaId, schemaRequest(SECOND_SCHEMA),
				HttpStatus.OK));
		secondRevisionId = updated.get("schemaRevisionId").getStringValue();
	}

	@Test
	void schemaListHasEbsiShape() throws IOException {
		JsonNode list = getJson(SCHEMAS);

		assertEquals(1, list.get("total").getLongValue());
		assertEquals(DEFAULT_PAGE_SIZE, list.get("pageSize").getIntValue());
		String first = absolute(SCHEMAS) + pageQuery(PageLinks.FIRST_PAGE, DEFAULT_PAGE_SIZE);
		assertEquals(first, list.get("self").getStringValue());
		for (String link : List.of("first", "prev", "next", "last")) {
			assertEquals(first, list.get("links").get(link).getStringValue(), link);
		}
		JsonNode item = list.get("items").get(0);
		assertEquals(schemaId, item.get("schemaId").getStringValue());
		assertEquals(absolute(SCHEMAS + "/" + schemaId), item.get("href").getStringValue());
	}

	@Test
	void schemaListPagesAcrossSeveralPages() throws IOException {
		List<String> expected = new ArrayList<>(List.of(schemaId));
		for (int i = 0; i < OTHER_SCHEMAS; i++) {
			expected.add(json(send(HttpMethod.POST, "/schema", schemaRequest(OTHER_SCHEMA_TEMPLATE.formatted(i)),
					HttpStatus.CREATED)).get("schemaId").getStringValue());
		}
		int lastPage = Math.ceilDiv(expected.size(), SMALL_PAGE_SIZE);

		List<String> listed = new ArrayList<>();
		String self = absolute(SCHEMAS) + pageQuery(PageLinks.FIRST_PAGE, SMALL_PAGE_SIZE);
		for (int page = PageLinks.FIRST_PAGE; page <= lastPage; page++) {
			JsonNode list = getJson(self);
			assertEquals(absolute(SCHEMAS) + pageQuery(page, SMALL_PAGE_SIZE), list.get("self").getStringValue());
			assertEquals(expected.size(), list.get("total").getLongValue());
			assertEquals(SMALL_PAGE_SIZE, list.get("pageSize").getIntValue());
			assertEquals(absolute(SCHEMAS) + pageQuery(lastPage, SMALL_PAGE_SIZE),
					list.get("links").get("last").getStringValue());
			assertEquals(absolute(SCHEMAS) + pageQuery(Math.max(page - 1, PageLinks.FIRST_PAGE), SMALL_PAGE_SIZE),
					list.get("links").get("prev").getStringValue());
			for (JsonNode item : list.get("items").values()) {
				listed.add(item.get("schemaId").getStringValue());
				assertEquals(HttpStatus.OK, get(item.get("href").getStringValue(), MediaType.APPLICATION_JSON_TYPE)
						.getStatus());
			}
			self = list.get("links").get("next").getStringValue();
		}

		assertEquals(expected, listed);
		assertEquals(absolute(SCHEMAS) + pageQuery(lastPage, SMALL_PAGE_SIZE), self);
	}

	@Test
	void emptyListLinksToFirstPage() throws IOException {
		schemaRepository.deleteAll();

		JsonNode list = getJson(SCHEMAS);

		assertEquals(0, list.get("total").getLongValue());
		assertEquals(0, list.get("items").size());
		String first = absolute(SCHEMAS) + pageQuery(PageLinks.FIRST_PAGE, DEFAULT_PAGE_SIZE);
		for (String link : List.of("first", "prev", "next", "last")) {
			assertEquals(first, list.get("links").get(link).getStringValue(), link);
		}
	}

	@Test
	void revisionsAreListedOldestFirst() throws IOException {
		JsonNode list = getJson(resolve(SCHEMA_PATH + "/revisions"));

		assertEquals(2, list.get("total").getLongValue());
		JsonNode items = list.get("items");
		assertEquals(List.of(firstRevisionId, secondRevisionId),
				List.of(items.get(0).get("schemaRevisionId").getStringValue(),
						items.get(1).get("schemaRevisionId").getStringValue()));
		assertEquals(absolute(resolve(REVISION_PATH)), items.get(0).get("href").getStringValue());
	}

	@Test
	void latestSchemaIsLatestRevision() throws IOException {
		assertEquals(getJson(resolve(SCHEMA_PATH)),
				getJson(resolve(SCHEMA_PATH + "/revisions/" + secondRevisionId)));
	}

	@ParameterizedTest
	@ValueSource(strings = {MediaType.APPLICATION_JSON, "application/ld+json"})
	void metadataIsListedAndReadableAsJsonAndJsonLd(String accept) throws IOException {
		MediaType mediaType = MediaType.of(accept);
		HttpResponse<String> listResponse = get(resolve(METADATA_PATH), mediaType);
		assertEquals(HttpStatus.OK, listResponse.getStatus(), listResponse.body());
		JsonNode list = json(listResponse);

		assertEquals(firstRevisionMetadataIds.size(), list.get("total").getLongValue());
		List<String> listed = new ArrayList<>();
		for (JsonNode item : list.get("items").values()) {
			String metadataId = item.get("metadataId").getStringValue();
			listed.add(metadataId);
			assertEquals(absolute(resolve(METADATA_PATH) + "/" + metadataId), item.get("href").getStringValue());
			HttpResponse<String> metadata = get(item.get("href").getStringValue(), mediaType);
			assertEquals(HttpStatus.OK, metadata.getStatus(), metadata.body());
			assertTrue(json(metadata).isObject());
		}
		assertEquals(firstRevisionMetadataIds, listed);
	}

	@Test
	void rawDocumentsRoundTripToTheirIds() throws IOException, NoSuchAlgorithmException {
		String firstRevision = getRaw(resolve(REVISION_PATH));
		assertEquals(firstRevisionId, hexSha256OfJcs(firstRevision));
		assertEquals(schemaId, idGenerator.schemaId(firstRevision));
		assertExactIntegers(json(firstRevision).get("examples").get(0));

		String secondRevision = getRaw(resolve(SCHEMA_PATH + "/revisions/" + secondRevisionId));
		assertEquals(secondRevisionId, hexSha256OfJcs(secondRevision));
		assertEquals(secondRevisionId, hexSha256OfJcs(getRaw(resolve(SCHEMA_PATH))));

		for (String metadataId : firstRevisionMetadataIds) {
			String metadata = getRaw(resolve(METADATA_PATH) + "/" + metadataId);
			assertEquals(metadataId, hexSha256OfJcs(metadata));
		}
		assertExactIntegers(json(getRaw(resolve(METADATA_PATH) + "/" + firstRevisionMetadataIds.get(0)))
				.get("numbers"));
	}

	@ParameterizedTest(name = "{0} -> {1}")
	@MethodSource("errorCases")
	void errorsAreProblemDetails(String path, HttpStatus expected) throws IOException {
		HttpResponse<String> response = get(resolve(path), MediaType.APPLICATION_JSON_TYPE);

		assertEquals(expected, response.getStatus(), response.body());
		assertEquals(MediaType.APPLICATION_JSON_PROBLEM_TYPE, response.getContentType().orElseThrow());
		Problem problem = jsonMapper.readValue(response.body(), Problem.class);
		assertEquals(Problem.ABOUT_BLANK, problem.type());
		assertEquals(expected.getCode(), problem.status());
		assertEquals(expected.getReason(), problem.title());
		assertFalse(problem.detail() == null || problem.detail().isBlank());
	}

	static Stream<Arguments> errorCases() {
		return Stream.of(
				// 400: malformed IDs
				Arguments.of(SCHEMAS + "/" + INVALID_ID, HttpStatus.BAD_REQUEST),
				Arguments.of(SCHEMAS + "/" + UNKNOWN_HEX_ID + "/revisions", HttpStatus.BAD_REQUEST),
				Arguments.of(SCHEMA_PATH + "/revisions/" + INVALID_ID, HttpStatus.BAD_REQUEST),
				Arguments.of(SCHEMA_PATH + "/revisions/" + INVALID_ID + "/metadata", HttpStatus.BAD_REQUEST),
				Arguments.of(METADATA_PATH + "/" + INVALID_ID, HttpStatus.BAD_REQUEST),
				// 400: paging values out of range or not numbers
				Arguments.of(SCHEMAS + pageAfterQuery("0"), HttpStatus.BAD_REQUEST),
				Arguments.of(SCHEMAS + pageSizeQuery("0"), HttpStatus.BAD_REQUEST),
				Arguments.of(SCHEMAS + pageSizeQuery("51"), HttpStatus.BAD_REQUEST),
				Arguments.of(SCHEMAS + pageAfterQuery("first"), HttpStatus.BAD_REQUEST),
				Arguments.of(SCHEMAS + pageSizeQuery("ten"), HttpStatus.BAD_REQUEST),
				Arguments.of(SCHEMA_PATH + "/revisions" + pageAfterQuery("-1"), HttpStatus.BAD_REQUEST),
				Arguments.of(METADATA_PATH + pageSizeQuery("51"), HttpStatus.BAD_REQUEST),
				// 404: unknown resources
				Arguments.of(SCHEMAS + "/" + UNKNOWN_SCHEMA_ID, HttpStatus.NOT_FOUND),
				Arguments.of(SCHEMAS + "/" + UNKNOWN_SCHEMA_ID + "/revisions", HttpStatus.NOT_FOUND),
				Arguments.of(SCHEMA_PATH + "/revisions/" + UNKNOWN_HEX_ID, HttpStatus.NOT_FOUND),
				Arguments.of(SCHEMA_PATH + "/revisions/" + UNKNOWN_HEX_ID + "/metadata", HttpStatus.NOT_FOUND),
				Arguments.of(METADATA_PATH + "/" + UNKNOWN_HEX_ID, HttpStatus.NOT_FOUND));
	}

	private void assertExactIntegers(JsonNode numbers) {
		JsonNode exact = numbers.get("exact");
		assertEquals(EXACT_INTEGERS.size(), exact.size());
		for (int i = 0; i < EXACT_INTEGERS.size(); i++) {
			BigDecimal actual = new BigDecimal(exact.get(i).getNumberValue().toString());
			assertEquals(0, new BigDecimal(EXACT_INTEGERS.get(i)).compareTo(actual), actual.toString());
		}
	}

	private String hexSha256OfJcs(String json) throws NoSuchAlgorithmException {
		byte[] hash = MessageDigest.getInstance(SHA_256)
				.digest(idGenerator.canonicalize(json).getBytes(StandardCharsets.UTF_8));
		return IdGenerator.HEX_PREFIX + HexFormat.of().formatHex(hash);
	}

	// Raw documents must be JSON objects served as application/json, not JSON strings.
	private String getRaw(String path) throws IOException {
		HttpResponse<String> response = get(path, MediaType.APPLICATION_JSON_TYPE);
		assertEquals(HttpStatus.OK, response.getStatus(), response.body());
		assertEquals(MediaType.APPLICATION_JSON_TYPE, response.getContentType().orElseThrow());
		assertTrue(json(response).isObject(), response.body());
		return response.body();
	}

	private JsonNode getJson(String path) throws IOException {
		HttpResponse<String> response = get(path, MediaType.APPLICATION_JSON_TYPE);
		assertEquals(HttpStatus.OK, response.getStatus(), response.body());
		return json(response);
	}

	// The client rejects literal brackets, which EBSI-style links carry in their query.
	private HttpResponse<String> get(String url, MediaType accept) {
		String encoded = url.replace("[", "%5B").replace("]", "%5D");
		return exchange(HttpRequest.<String>GET(encoded).header(HttpHeaders.ACCEPT, accept.toString()));
	}

	private HttpResponse<String> send(HttpMethod method, String path, String body, HttpStatus expected) {
		MutableHttpRequest<String> request = HttpRequest.<String>create(method, path)
				.contentType(MediaType.APPLICATION_JSON_TYPE)
				.body(body);
		HttpResponse<String> response = exchange(request);
		assertEquals(expected, response.getStatus(), response.body());
		return response;
	}

	private HttpResponse<String> exchange(HttpRequest<String> request) {
		try {
			return client.toBlocking().exchange(request, String.class);
		} catch (HttpClientResponseException e) {
			return toStringResponse(e.getResponse());
		}
	}

	private static HttpResponse<String> toStringResponse(HttpResponse<?> error) {
		MutableHttpResponse<String> response = HttpResponse.status(error.getStatus());
		error.getHeaders().forEachValue(response::header);
		return response.body(error.getBody(String.class).orElse(null));
	}

	private String absolute(String path) {
		return baseUrl + path;
	}

	private String resolve(String path) {
		return path.replace(SCHEMA_ID, schemaId).replace(REVISION_ID, firstRevisionId);
	}

	private JsonNode json(HttpResponse<String> response) throws IOException {
		return json(response.body());
	}

	private JsonNode json(String body) throws IOException {
		return jsonMapper.readValue(body, JsonNode.class);
	}

	private static List<String> strings(JsonNode array) {
		List<String> values = new ArrayList<>();
		array.values().forEach(value -> values.add(value.getStringValue()));
		return values;
	}

	private static String pageQuery(int pageAfter, int pageSize) {
		return "?page[after]=" + pageAfter + "&page[size]=" + pageSize;
	}

	private static String pageAfterQuery(String value) {
		return "?page[after]=" + value;
	}

	private static String pageSizeQuery(String value) {
		return "?page[size]=" + value;
	}

	private static String schemaRequest(String schema, String... metadata) {
		return metadata.length == 0
				? "{\"schema\":" + schema + "}"
				: "{\"schema\":" + schema + ",\"metadata\":[" + String.join(",", metadata) + "]}";
	}
}
