package org.fiware.iam.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.micronaut.json.tree.JsonNode;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;
import org.fiware.iam.exception.InvalidContentException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class JsonContentValidatorTest {

	private static final String DOCUMENT = "schema";
	private static final String VALID = "valid";
	private static final String NUMBER_KEY = "n";
	private static final String NUMBER_POINTER = "/" + NUMBER_KEY;

	private static final Function<String, JsonNode> IN_VALUE =
			s -> JsonNode.createObjectNode(Map.of("key", JsonNode.createStringNode(s)));
	private static final Function<String, JsonNode> IN_KEY =
			s -> JsonNode.createObjectNode(Map.of(s, JsonNode.createStringNode(VALID)));
	private static final Function<String, JsonNode> IN_NESTED_ARRAY = s -> JsonNode.createObjectNode(Map.of("a",
			JsonNode.createArrayNode(List.of(JsonNode.createObjectNode(Map.of(s, JsonNode.nullNode()))))));

	static Stream<Arguments> placements() {
		return Stream.of(Arguments.of(IN_VALUE), Arguments.of(IN_KEY), Arguments.of(IN_NESTED_ARRAY));
	}

	static Stream<Arguments> invalidStrings() {
		return placements().flatMap(placement -> Stream.of("a\u0000b", "\ud800", "x\udc00", "\ude00\ud83d")
				.map(s -> Arguments.of(s, placement.get()[0])));
	}

	static Stream<Arguments> validStrings() {
		return placements().flatMap(placement -> Stream.of("😀", "plain", "€\u0001")
				.map(s -> Arguments.of(s, placement.get()[0])));
	}

	@ParameterizedTest
	@MethodSource("invalidStrings")
	void rejectsNulAndUnpairedSurrogates(String value, Function<String, JsonNode> placement) {
		assertThrows(InvalidContentException.class,
				() -> JsonContentValidator.validateObject(placement.apply(value), DOCUMENT));
	}

	@ParameterizedTest
	@MethodSource("validStrings")
	void acceptsValidStringsIncludingSurrogatePairs(String value, Function<String, JsonNode> placement) {
		assertDoesNotThrow(() -> JsonContentValidator.validateNonEmptyObject(placement.apply(value), DOCUMENT));
	}

	static Stream<JsonNode> nonObjects() {
		return Stream.of(null, JsonNode.nullNode(), JsonNode.createStringNode(VALID),
				JsonNode.createArrayNode(List.of()), JsonNode.createNumberNode(1));
	}

	@ParameterizedTest
	@MethodSource("nonObjects")
	void rejectsNonObjects(JsonNode node) {
		assertThrows(InvalidContentException.class, () -> JsonContentValidator.validateObject(node, DOCUMENT));
	}

	@Test
	void schemaMustNotBeEmptyButMetadataMay() {
		JsonNode empty = JsonNode.createObjectNode(Map.of());
		assertThrows(InvalidContentException.class, () -> JsonContentValidator.validateNonEmptyObject(empty, DOCUMENT));
		assertDoesNotThrow(() -> JsonContentValidator.validateObject(empty, DOCUMENT));
	}

	// Number rule: anything whose nearest double is finite and that PostgreSQL can store and return is accepted.
	@ParameterizedTest
	@ValueSource(strings = {"9007199254740993", "9223372036854775807", "-9223372036854775808",
			"0.1000000000000000000000001", "1e300", "1E-7", "-0", "1.50", "1e-400"})
	void acceptsStorableFiniteNumbers(String number) {
		assertDoesNotThrow(() -> JsonContentValidator.validateObject(numberDocument(number), DOCUMENT));
	}

	@ParameterizedTest
	@ValueSource(strings = {"1e400", "-1e400", "1e-20000", "1E-1000", "-1E-1000", "1.5E-999"})
	void rejectsNumbersThatCannotBeCanonicalizedOrStored(String number) {
		InvalidContentException e = assertThrows(InvalidContentException.class,
				() -> JsonContentValidator.validateObject(numberDocument(number), DOCUMENT));
		assertTrue(e.getMessage().contains(NUMBER_POINTER), e.getMessage());
	}

	// BigDecimal keeps every test value exact, as the request decoder does.
	private static JsonNode numberDocument(String number) {
		return JsonNode.createObjectNode(Map.of(NUMBER_KEY, JsonNode.createNumberNode(new BigDecimal(number))));
	}
}
