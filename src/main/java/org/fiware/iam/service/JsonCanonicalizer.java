package org.fiware.iam.service;

import io.micronaut.json.tree.JsonNode;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Map;
import java.util.TreeMap;

/**
 * JSON Canonicalization Scheme (RFC 8785) over {@link JsonNode} trees.
 * Callers must reject numbers whose nearest double is infinite first; see {@link JsonContentValidator}.
 */
public final class JsonCanonicalizer {

	// ECMAScript Number::toString switches to exponent notation outside 10^-7 < |x| < 10^21.
	private static final int MAX_PLAIN_DECIMAL_EXPONENT = 21;
	private static final int MIN_PLAIN_DECIMAL_EXPONENT = -6;
	// Java's Double.toString prints at least two significant digits even when one would round-trip.
	private static final int JAVA_MIN_SIGNIFICANT_DIGITS = 2;
	private static final MathContext ONE_DIGIT = new MathContext(1, RoundingMode.HALF_EVEN);
	private static final char FIRST_PRINTABLE = 0x20;
	private static final String HEX_ESCAPE_FORMAT = "\\u%04x";

	private JsonCanonicalizer() {
	}

	/** Canonical form of the tree; numbers are serialised as their nearest double, as in ECMAScript. */
	public static String canonicalize(JsonNode node) {
		StringBuilder out = new StringBuilder();
		write(node, out);
		return out.toString();
	}

	private static void write(JsonNode node, StringBuilder out) {
		if (node.isObject()) {
			// String.compareTo orders by UTF-16 code units, as RFC 8785 requires.
			Map<String, JsonNode> sorted = new TreeMap<>();
			node.entries().forEach(entry -> sorted.put(entry.getKey(), entry.getValue()));
			out.append('{');
			boolean first = true;
			for (Map.Entry<String, JsonNode> entry : sorted.entrySet()) {
				if (!first) {
					out.append(',');
				}
				first = false;
				writeString(entry.getKey(), out);
				out.append(':');
				write(entry.getValue(), out);
			}
			out.append('}');
		} else if (node.isArray()) {
			out.append('[');
			boolean first = true;
			for (JsonNode value : node.values()) {
				if (!first) {
					out.append(',');
				}
				first = false;
				write(value, out);
			}
			out.append(']');
		} else if (node.isString()) {
			writeString(node.getStringValue(), out);
		} else if (node.isNumber()) {
			out.append(formatNumber(toDouble(node.getNumberValue())));
		} else if (node.isBoolean()) {
			out.append(node.getBooleanValue());
		} else {
			out.append("null");
		}
	}

	private static void writeString(String value, StringBuilder out) {
		out.append('"');
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			switch (c) {
				case '"' -> out.append("\\\"");
				case '\\' -> out.append("\\\\");
				case '\b' -> out.append("\\b");
				case '\f' -> out.append("\\f");
				case '\n' -> out.append("\\n");
				case '\r' -> out.append("\\r");
				case '\t' -> out.append("\\t");
				default -> {
					if (c < FIRST_PRINTABLE) {
						out.append(HEX_ESCAPE_FORMAT.formatted((int) c));
					} else {
						out.append(c);
					}
				}
			}
		}
		out.append('"');
	}

	/** Nearest double of an exact JSON number; infinite if it overflows. */
	public static double toDouble(Number number) {
		return switch (number) {
			case BigDecimal decimal -> decimal.doubleValue();
			case BigInteger integer -> integer.doubleValue();
			default -> number.doubleValue();
		};
	}

	/** ECMAScript Number::toString of a finite double (RFC 8785 section 3.2.2.3). */
	public static String formatNumber(double value) {
		if (!Double.isFinite(value)) {
			throw new IllegalArgumentException("JCS cannot serialise " + value);
		}
		if (value == 0) {
			// Covers -0, which ECMAScript prints as "0".
			return "0";
		}
		BigDecimal shortest = shortestDecimal(Math.abs(value));
		String digits = shortest.unscaledValue().toString();
		int digitCount = digits.length();
		// value = 0.digits * 10^exponent
		int exponent = digitCount - shortest.scale();
		StringBuilder out = new StringBuilder();
		if (value < 0) {
			out.append('-');
		}
		if (digitCount <= exponent && exponent <= MAX_PLAIN_DECIMAL_EXPONENT) {
			out.append(digits).repeat('0', exponent - digitCount);
		} else if (0 < exponent && exponent <= MAX_PLAIN_DECIMAL_EXPONENT) {
			out.append(digits, 0, exponent).append('.').append(digits, exponent, digitCount);
		} else if (MIN_PLAIN_DECIMAL_EXPONENT < exponent && exponent <= 0) {
			out.append("0.").repeat('0', -exponent).append(digits);
		} else {
			out.append(digits.charAt(0));
			if (digitCount > 1) {
				out.append('.').append(digits, 1, digitCount);
			}
			int scientificExponent = exponent - 1;
			out.append('e').append(scientificExponent > 0 ? "+" : "-").append(Math.abs(scientificExponent));
		}
		return out.toString();
	}

	/** Shortest decimal that rounds to the positive double, closest to it on ties of length. */
	private static BigDecimal shortestDecimal(double value) {
		BigDecimal javaShortest = new BigDecimal(Double.toString(value)).stripTrailingZeros();
		if (javaShortest.precision() == JAVA_MIN_SIGNIFICANT_DIGITS) {
			BigDecimal oneDigit = new BigDecimal(value).round(ONE_DIGIT);
			if (oneDigit.doubleValue() == value) {
				return oneDigit.stripTrailingZeros();
			}
		}
		return javaShortest;
	}
}
