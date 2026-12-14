package org.fiware.iam.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

// Pins the JCS library behind IdGenerator.canonicalize to the RFC 8785 test vectors, since IDs depend on it.
class JsonCanonicalizationTest {

	private final IdGenerator idGenerator = new IdGenerator();

	// RFC 8785 Appendix B: IEEE-754 bit patterns and their ECMAScript serialisation.
	@ParameterizedTest
	@CsvSource({
			"0000000000000000, 0",
			"8000000000000000, 0",
			"0000000000000001, 5e-324",
			"8000000000000001, -5e-324",
			"7fefffffffffffff, 1.7976931348623157e+308",
			"ffefffffffffffff, -1.7976931348623157e+308",
			"4340000000000000, 9007199254740992",
			"c340000000000000, -9007199254740992",
			"4430000000000000, 295147905179352830000",
			"44b52d02c7e14af5, 9.999999999999997e+22",
			"44b52d02c7e14af6, 1e+23",
			"44b52d02c7e14af7, 1.0000000000000001e+23",
			"444b1ae4d6e2ef4e, 999999999999999700000",
			"444b1ae4d6e2ef4f, 999999999999999900000",
			"444b1ae4d6e2ef50, 1e+21",
			"3eb0c6f7a0b5ed8c, 9.999999999999997e-7",
			"3eb0c6f7a0b5ed8d, 0.000001",
			"41b3de4355555553, 333333333.3333332",
			"41b3de4355555554, 333333333.33333325",
			"41b3de4355555555, 333333333.3333333",
			"41b3de4355555556, 333333333.3333334",
			"41b3de4355555557, 333333333.33333343",
			"becbf647612f3696, -0.0000033333333333333333",
			"43143ff3c1cb0959, 1424953923781206.2"
	})
	void formatsNumbersLikeEcmaScript(String ieeeHex, String expected) {
		double value = Double.longBitsToDouble(Long.parseUnsignedLong(ieeeHex, 16));

		assertEquals("[" + expected + "]", idGenerator.canonicalize("[" + Double.toString(value) + "]"));
	}

	// RFC 8785 section 3.2.2.2: only these characters are escaped, everything else is written verbatim.
	static Stream<Arguments> stringEscapes() {
		return Stream.of(
				Arguments.of("\"\\u20ac$\\u000F\\u000aA'\\u0042\\u0022\\u005c\\\\\\\"\\/\"",
						"\"\u20ac$\\u000f\\nA'B\\\"\\\\\\\\\\\"/\""),
				Arguments.of("\"\\b\\f\\r\\t\"", "\"\\b\\f\\r\\t\""),
				Arguments.of("\"\\u001f\\u007f\\u00f6\"", "\"\\u001f\u007f\u00f6\""),
				Arguments.of("\"\\ud83d\\ude00\"", "\"\ud83d\ude00\""));
	}

	@ParameterizedTest
	@MethodSource("stringEscapes")
	void escapesStrings(String json, String expected) {
		assertEquals("[" + expected + "]", idGenerator.canonicalize("[" + json + "]"));
	}

	// RFC 8785 section 3.2.3: keys are sorted by UTF-16 code units, recursively, arrays keep their order.
	@Test
	void sortsKeysByUtf16CodeUnits() {
		String nested = "{\"b\":null,\"a\":[false,1]}";
		String json = "{\"\u20ac\":%1$s,\"\\r\":%1$s,\"\ufb33\":%1$s,\"1\":%1$s,\"\ud83d\ude00\":%1$s,\"\u0080\":%1$s,\"\u00f6\":%1$s}"
				.formatted(nested);

		String sortedNested = "{\"a\":[false,1],\"b\":null}";
		String expected = "{\"\\r\":%1$s,\"1\":%1$s,\"\u0080\":%1$s,\"\u00f6\":%1$s,\"\u20ac\":%1$s,\"\ud83d\ude00\":%1$s,\"\ufb33\":%1$s}"
				.formatted(sortedNested);
		assertEquals(expected, idGenerator.canonicalize(json));
	}
}
