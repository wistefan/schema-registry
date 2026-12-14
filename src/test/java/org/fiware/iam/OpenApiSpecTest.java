package org.fiware.iam;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.swagger.parser.OpenAPIParser;
import io.swagger.v3.parser.core.models.ParseOptions;
import io.swagger.v3.parser.core.models.SwaggerParseResult;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Guards the API contracts in {@code api/} against syntax and schema errors. */
class OpenApiSpecTest {

	private static final String SPEC_DIR = "api/";

	@ParameterizedTest
	@ValueSource(strings = {"trusted-schemas-registry.yaml", "schema-management.yaml"})
	void specParsesWithoutErrors(String specFile) {
		ParseOptions options = new ParseOptions();
		options.setResolve(true);
		SwaggerParseResult result = new OpenAPIParser().readLocation(SPEC_DIR + specFile, null, options);

		assertNotNull(result.getOpenAPI(), () -> specFile + " could not be read: " + result.getMessages());
		assertTrue(result.getMessages() == null || result.getMessages().isEmpty(),
				() -> specFile + " has errors: " + result.getMessages());
	}
}
