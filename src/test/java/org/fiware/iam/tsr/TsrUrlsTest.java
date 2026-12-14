package org.fiware.iam.tsr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.http.HttpRequest;
import java.util.stream.Stream;
import org.fiware.iam.exception.InvalidRequestException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class TsrUrlsTest {

	private static final String REQUEST_HOST = "http://request-host:8080";
	private static final String NO_BASE_URL = "";
	private static final String BASE_URL = "https://tsr.example.org";
	private static final int TSR_PORT = 8080;
	private static final int MANAGEMENT_PORT = 8081;

	@ParameterizedTest
	@CsvSource(delimiter = '|', emptyValue = "", value = {
			"''                           | http://request-host:8080/trusted-schemas-registry/v3/schemas/zId",
			"https://tsr.example.org      | https://tsr.example.org/trusted-schemas-registry/v3/schemas/zId",
			"https://tsr.example.org/     | https://tsr.example.org/trusted-schemas-registry/v3/schemas/zId",
			"https://example.org/registry | https://example.org/registry/trusted-schemas-registry/v3/schemas/zId"})
	void schemaUriUsesConfiguredBaseOrRequestHost(String baseUrl, String expected) {
		TsrUrls urls = new TsrUrls(baseUrl, request -> REQUEST_HOST, MANAGEMENT_PORT, () -> TSR_PORT);

		assertEquals(expected, TsrUrls.schemaUri(urls.baseUrl(HttpRequest.GET("/schema")), "zId").toString());
	}

	@ParameterizedTest
	@MethodSource("resourceUrls")
	void resourceUrlsExtendTheApiPath(String actual, String expectedSuffix) {
		assertEquals(BASE_URL + TsrUrls.API_PATH + expectedSuffix, actual);
	}

	static Stream<Arguments> resourceUrls() {
		return Stream.of(
				Arguments.of(TsrUrls.schemasUrl(BASE_URL), "/schemas"),
				Arguments.of(TsrUrls.schemaUrl(BASE_URL, "zS"), "/schemas/zS"),
				Arguments.of(TsrUrls.revisionsUrl(BASE_URL, "zS"), "/schemas/zS/revisions"),
				Arguments.of(TsrUrls.revisionUrl(BASE_URL, "zS", "0xR"), "/schemas/zS/revisions/0xR"),
				Arguments.of(TsrUrls.metadataListUrl(BASE_URL, "zS", "0xR"), "/schemas/zS/revisions/0xR/metadata"),
				Arguments.of(TsrUrls.metadataUrl(BASE_URL, "zS", "0xR", "0xM"),
						"/schemas/zS/revisions/0xR/metadata/0xM"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"https://tsr example.org", "tsr.example.org", "/registry"})
	void invalidConfiguredBaseUrlIsRejected(String baseUrl) {
		assertThrows(ConfigurationException.class, () -> new TsrUrls(baseUrl, request -> REQUEST_HOST, MANAGEMENT_PORT, () -> TSR_PORT));
	}

	@ParameterizedTest
	@ValueSource(strings = {"http://a b", "http://host:8080|x", "request-host"})
	void invalidRequestHostIsRejected(String resolvedHost) {
		TsrUrls urls = new TsrUrls(NO_BASE_URL, request -> resolvedHost, MANAGEMENT_PORT, () -> TSR_PORT);

		assertThrows(InvalidRequestException.class, () -> urls.baseUrl(HttpRequest.GET("/schema")));
	}

	// Only a request received on the management port that names that port in its Host is moved to the TSR port.
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"http://localhost:8081/schema | http://mgmt-host:8081  | http://mgmt-host:8080",
			"http://localhost:8081/schema | https://tsr.example.org | https://tsr.example.org",
			"http://localhost:8080/schema | http://proxy:8081       | http://proxy:8081"})
	void managementPortIsReplacedByTsrPort(String requestUri, String resolvedHost, String expected) {
		TsrUrls urls = new TsrUrls(NO_BASE_URL, request -> resolvedHost, MANAGEMENT_PORT, () -> TSR_PORT);

		assertEquals(expected, urls.baseUrl(HttpRequest.GET(requestUri)));
	}
}
