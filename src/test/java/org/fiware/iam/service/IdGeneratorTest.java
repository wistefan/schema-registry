package org.fiware.iam.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.util.HexFormat;
import java.util.regex.Pattern;
import org.fiware.iam.PostgresTestBase;
import org.fiware.iam.exception.InvalidContentException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@MicronautTest(transactional = false)
class IdGeneratorTest extends PostgresTestBase {

	// ID patterns from api/schema-management.yaml.
	private static final Pattern HEX_ID = Pattern.compile("^0x[0-9a-f]{64}$");
	private static final Pattern SCHEMA_ID = Pattern.compile("^z[1-9A-HJ-NP-Za-km-z]+$");
	private static final String DOCUMENT = "test document";
	private static final String NUMBER_DOCUMENT = "{\"n\":%s}";
	// 1e300 as Postgres jsonb returns it: a plain integer with 300 zeros.
	private static final String JSONB_1E300 = "1" + "0".repeat(300);

	@Inject
	IdGenerator idGenerator;

	@Inject
	JsonMapper jsonMapper;

	// Expected values computed independently with Python hashlib and a reference base58 encoder.
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"{\"a\":\"x\",\"b\":1}|0xcdab067e9f3beb32d1252cfd63e492592fecbf591b0d08cadb24bb17f3864246|zEqqqMie4w4xhCs1SLiGi9J6UeAiJqhJXS13yideXTXLq",
			"{\"b\": 1, \"a\": \"x\"}|0xcdab067e9f3beb32d1252cfd63e492592fecbf591b0d08cadb24bb17f3864246|zEqqqMie4w4xhCs1SLiGi9J6UeAiJqhJXS13yideXTXLq",
			"{\"type\":\"object\",\"$schema\":\"https://json-schema.org/draft/2020-12/schema\"}|0xccb5a9d66e068ea8f4e205788589675a48e9e3754a840d8ac10120d14238e914|zEn6qPvUTgRFZLh8Mq2Hu3sSukgXdgnzAAhwLF6LSBBQw",
			"{}|0x44136fa355b3678a1146ad16f7e8649e94fb4fc21fe77e8310c060f61caaff8a|z5ajuwjHoLj33yG5t5UFsJtUb3vnRaJQEMPqSLz6VyoHK"
	})
	void derivesKnownIds(String json, String expectedHexId, String expectedSchemaId) {
		assertEquals(expectedHexId, idGenerator.revisionId(json));
		assertEquals(expectedHexId, idGenerator.metadataId(json));
		assertEquals(expectedSchemaId, idGenerator.schemaId(json));
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"{\"type\":\"object\"}",
			"{\"properties\":{\"name\":{\"type\":\"string\"}},\"required\":[\"name\"]}",
			"{\"😀\":[1.5,null,true,\"€\"]}"
	})
	void idsMatchSpecPatterns(String json) {
		assertTrue(HEX_ID.matcher(idGenerator.revisionId(json)).matches());
		assertTrue(HEX_ID.matcher(idGenerator.metadataId(json)).matches());
		assertTrue(SCHEMA_ID.matcher(idGenerator.schemaId(json)).matches());
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"{\"a\":{\"y\":[1,{\"q\":1,\"p\":2}],\"x\":null},\"b\":true}|{\"b\":true,\"a\":{\"x\":null,\"y\":[1,{\"p\":2,\"q\":1}]}}",
			"{\"z\":1,\"m\":2,\"a\":3}|{ \"a\" : 3 , \"m\" : 2 , \"z\" : 1 }"
	})
	void idsIgnoreKeyOrderAndWhitespace(String json, String reordered) {
		assertEquals(idGenerator.revisionId(json), idGenerator.revisionId(reordered));
		assertEquals(idGenerator.schemaId(json), idGenerator.schemaId(reordered));
	}

	@Test
	void arrayOrderChangesId() {
		assertNotEquals(idGenerator.revisionId("{\"a\":[1,2]}"), idGenerator.revisionId("{\"a\":[2,1]}"));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"|''",
			"00|1",
			"000001|112",
			"00ff|15Q",
			"68656c6c6f20776f726c64|StV1DL6CwTryKyV"
	})
	void encodesBase58btc(String hex, String expected) {
		assertEquals(expected, IdGenerator.base58btc(HexFormat.of().parseHex(hex == null ? "" : hex)));
	}

	// Number rule: IDs use the nearest double in ECMAScript form, so anything that stays finite is accepted.
	@ParameterizedTest
	@CsvSource({
			"9007199254740991, 9007199254740991",
			"9007199254740992, 9007199254740992",
			"9007199254740993, 9007199254740992",
			"9223372036854775807, 9223372036854776000",
			"-9223372036854775808, -9223372036854776000",
			"1152921504606846976, 1152921504606847000",
			"0.1, 0.1",
			"0.1000000000000000000000001, 0.1",
			"1e300, 1e+300",
			"1E-7, 1e-7",
			"-0, 0",
			"1.50, 1.5",
			"1e-400, 0"
	})
	void canonicalizesAcceptedNumbers(String number, String expected) throws IOException {
		String json = NUMBER_DOCUMENT.formatted(number);
		JsonContentValidator.validateObject(parse(json), DOCUMENT);
		assertEquals(NUMBER_DOCUMENT.formatted(expected), idGenerator.canonicalize(json));
	}

	@Test
	void canonicalizesJsonbOutputOfLargeNumberBackToItsId() {
		assertEquals(idGenerator.revisionId(NUMBER_DOCUMENT.formatted("1e300")),
				idGenerator.revisionId(NUMBER_DOCUMENT.formatted(JSONB_1E300)));
		assertEquals(NUMBER_DOCUMENT.formatted("1e+300"), idGenerator.canonicalize(NUMBER_DOCUMENT.formatted(JSONB_1E300)));
	}

	@ParameterizedTest
	@ValueSource(strings = {"1e400", "-1e400", "1e-20000", "1E-1000", "-1E-1000", "1.5E-999"})
	void rejectsNumbersThatCannotBeCanonicalizedOrStored(String number) throws IOException {
		JsonNode node = parse(NUMBER_DOCUMENT.formatted(number));
		InvalidContentException e = assertThrows(InvalidContentException.class,
				() -> JsonContentValidator.validateObject(node, DOCUMENT));
		assertTrue(e.getMessage().contains("/n"), e.getMessage());
	}

	private JsonNode parse(String json) throws IOException {
		return jsonMapper.readValue(json, JsonNode.class);
	}
}
