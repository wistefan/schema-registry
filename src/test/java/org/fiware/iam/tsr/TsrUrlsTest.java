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

	@ParameterizedTest
	@CsvSource(delimiter = '|', emptyValue = "", value = {
			"''                           | http://request-host:8080/trusted-schemas-registry/v3/schemas/zId",
			"https://tsr.example.org      | https://tsr.example.org/trusted-schemas-registry/v3/schemas/zId",
			"https://tsr.example.org/     | https://tsr.example.org/trusted-schemas-registry/v3/schemas/zId",
			"https://example.org/registry | https://example.org/registry/trusted-schemas-registry/v3/schemas/zId"})
	void schemaUriUsesConfiguredBaseOrRequestHost(String baseUrl, String expected) {
		TsrUrls urls = new TsrUrls(baseUrl, request -> REQUEST_HOST);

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
		assertThrows(ConfigurationException.class, () -> new TsrUrls(baseUrl, request -> REQUEST_HOST));
	}

	@ParameterizedTest
	@ValueSource(strings = {"http://a b", "http://host:8080|x", "request-host"})
	void invalidRequestHostIsRejected(String resolvedHost) {
		TsrUrls urls = new TsrUrls(NO_BASE_URL, request -> resolvedHost);

		assertThrows(InvalidRequestException.class, () -> urls.baseUrl(HttpRequest.GET("/schema")));
	}
}
