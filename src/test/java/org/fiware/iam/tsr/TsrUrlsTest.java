package org.fiware.iam.tsr;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.micronaut.http.HttpRequest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TsrUrlsTest {

	private static final String REQUEST_HOST = "http://request-host:8080";

	@ParameterizedTest
	@CsvSource(delimiter = '|', emptyValue = "", value = {
			"''                           | http://request-host:8080/trusted-schemas-registry/v3/schemas/zId",
			"https://tsr.example.org      | https://tsr.example.org/trusted-schemas-registry/v3/schemas/zId",
			"https://tsr.example.org/     | https://tsr.example.org/trusted-schemas-registry/v3/schemas/zId",
			"https://example.org/registry | https://example.org/registry/trusted-schemas-registry/v3/schemas/zId"})
	void schemaUrlUsesConfiguredBaseOrRequestHost(String baseUrl, String expected) {
		TsrUrls urls = new TsrUrls(baseUrl, request -> REQUEST_HOST);

		assertEquals(expected, urls.schemaUrl(HttpRequest.GET("/schema"), "zId"));
	}
}
