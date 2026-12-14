package org.fiware.iam.service;

import io.micronaut.json.tree.JsonNode;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Map;
import org.fiware.iam.exception.InvalidContentException;
import tools.jackson.core.StreamReadConstraints;

/**
 * Rejects JSON that could not be hashed or stored exactly as sent, before anything reaches JCS or Postgres jsonb.
 * Throws {@link InvalidContentException} with a message naming the offending value and its JSON pointer.
 */
public final class JsonContentValidator {

	// Postgres numeric limits (NUMERIC_DSCALE_MAX and weight limit); jsonb raises 22003 beyond them.
	static final int MAX_DIGITS_AFTER_POINT = 16383;
	static final int MAX_DIGITS_BEFORE_POINT = 131072;
	// jsonb returns numbers in plain notation (1E-1500 comes back as 0.000...1), and the mapper reading stored
	// content rejects number tokens with more digits than this, which would make the stored document unreadable.
	static final int MAX_STORED_NUMBER_DIGITS = StreamReadConstraints.DEFAULT_MAX_NUM_LEN;
	// numeric_out always writes at least one integer digit ("0.5", "0").
	private static final int MIN_INTEGER_DIGITS = 1;
	private static final char NUL = '\u0000';
	private static final String ROOT_POINTER = "";

	private JsonContentValidator() {
	}

	/** Requires a non-empty JSON object and valid content; {@code document} names it in error messages. */
	public static void validateNonEmptyObject(JsonNode node, String document) {
		validateObject(node, document);
		if (node.size() == 0) {
			throw new InvalidContentException("The %s must not be an empty JSON object.".formatted(document));
		}
	}

	/** Requires a JSON object with valid content; {@code document} names it in error messages. */
	public static void validateObject(JsonNode node, String document) {
		if (node == null || !node.isObject()) {
			throw new InvalidContentException("The %s must be a JSON object.".formatted(document));
		}
		validate(node, document, ROOT_POINTER);
	}

	private static void validate(JsonNode node, String document, String pointer) {
		if (node.isObject()) {
			for (Map.Entry<String, JsonNode> entry : node.entries()) {
				// Reported at the parent, so the message never echoes the invalid key itself.
				validateString(entry.getKey(), document, pointer, "a key");
				validate(entry.getValue(), document, pointer + "/" + escapePointerToken(entry.getKey()));
			}
		} else if (node.isArray()) {
			int index = 0;
			for (JsonNode value : node.values()) {
				validate(value, document, pointer + "/" + index++);
			}
		} else if (node.isString()) {
			validateString(node.getStringValue(), document, pointer, "the string");
		} else if (node.isNumber()) {
			validateNumber(node.getNumberValue(), document, pointer);
		}
	}

	private static void validateString(String value, String document, String pointer, String kind) {
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			if (c == NUL) {
				throw invalid(document, pointer, "%s contains \\u0000, which PostgreSQL cannot store".formatted(kind));
			}
			if (Character.isHighSurrogate(c) && i + 1 < value.length()
					&& Character.isLowSurrogate(value.charAt(i + 1))) {
				i++;
			} else if (Character.isSurrogate(c)) {
				throw invalid(document, pointer, "%s contains the unpaired UTF-16 surrogate \\u%04x"
						.formatted(kind, (int) c));
			}
		}
	}

	private static void validateNumber(Number number, String document, String pointer) {
		BigDecimal exact = toBigDecimal(number);
		if (exact == null) {
			throw invalid(document, pointer, "number %s is not finite".formatted(number));
		}
		if (exact.scale() > MAX_DIGITS_AFTER_POINT
				|| exact.precision() - exact.scale() > MAX_DIGITS_BEFORE_POINT) {
			throw invalid(document, pointer,
					"number %s exceeds the PostgreSQL numeric range".formatted(exact));
		}
		int storedDigits = storedDigits(exact);
		if (storedDigits > MAX_STORED_NUMBER_DIGITS) {
			throw invalid(document, pointer,
					"number %s has %d digits in the plain notation PostgreSQL returns, more than %d"
							.formatted(exact, storedDigits, MAX_STORED_NUMBER_DIGITS));
		}
		if (!Double.isFinite(JsonCanonicalizer.toDouble(number))) {
			throw invalid(document, pointer,
					"number %s is out of the IEEE-754 double range required for canonicalization".formatted(exact));
		}
	}

	/** Digit count of the value as jsonb prints it, counted like the JSON parser does (no sign or point). */
	private static int storedDigits(BigDecimal exact) {
		int integerDigits = exact.signum() == 0 ? MIN_INTEGER_DIGITS : exact.precision() - exact.scale();
		return Math.max(MIN_INTEGER_DIGITS, integerDigits) + Math.max(0, exact.scale());
	}

	/** Exact value of a tree number; {@code null} for non-finite floating point values. */
	private static BigDecimal toBigDecimal(Number number) {
		return switch (number) {
			case BigDecimal decimal -> decimal;
			case BigInteger integer -> new BigDecimal(integer);
			case Double d when !Double.isFinite(d) -> null;
			case Float f when !Float.isFinite(f) -> null;
			case Double d -> new BigDecimal(Double.toString(d));
			case Float f -> new BigDecimal(Float.toString(f));
			default -> BigDecimal.valueOf(number.longValue());
		};
	}

	private static String escapePointerToken(String key) {
		return key.replace("~", "~0").replace("/", "~1");
	}

	private static InvalidContentException invalid(String document, String pointer, String problem) {
		String location = pointer.isEmpty() ? "/" : pointer;
		return new InvalidContentException("Invalid %s at %s: %s.".formatted(document, location, problem));
	}
}
