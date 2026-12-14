package org.fiware.iam.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.micronaut.json.tree.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;
import org.fiware.iam.exception.InvalidContentException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class JsonContentValidatorTest {

	private static final String DOCUMENT = "schema";
	private static final String VALID = "valid";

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
}
