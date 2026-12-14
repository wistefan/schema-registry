package org.fiware.iam.service;

import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Derives content-hash IDs from the stored JSON text: sha256 over its RFC 8785 canonical form.
 * Input must already have passed {@link JsonContentValidator}.
 */
@Singleton
public class IdGenerator {

	/** Prefix of hex-encoded IDs (revision and metadata). */
	public static final String HEX_PREFIX = "0x";
	/** Multibase prefix of base58btc-encoded IDs (schema). */
	public static final String MULTIBASE_BASE58BTC_PREFIX = "z";

	private static final String HASH_ALGORITHM = "SHA-256";
	private static final String BASE58_ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
	private static final BigInteger BASE58_RADIX = BigInteger.valueOf(BASE58_ALPHABET.length());
	private static final HexFormat HEX = HexFormat.of();

	private final JsonMapper jsonMapper;

	public IdGenerator(JsonMapper jsonMapper) {
		this.jsonMapper = jsonMapper;
	}

	/** {@code 0x} + hex(sha256(JCS(schema))). */
	public String revisionId(String schemaJson) {
		return HEX_PREFIX + HEX.formatHex(sha256(schemaJson));
	}

	/** {@code z} + base58btc(sha256(JCS(first revision))). */
	public String schemaId(String firstRevisionJson) {
		return MULTIBASE_BASE58BTC_PREFIX + base58btc(sha256(firstRevisionJson));
	}

	/** {@code 0x} + hex(sha256(JCS(metadata))). */
	public String metadataId(String metadataJson) {
		return HEX_PREFIX + HEX.formatHex(sha256(metadataJson));
	}

	/** RFC 8785 canonical form of the JSON text. */
	public String canonicalize(String json) {
		try {
			return JsonCanonicalizer.canonicalize(jsonMapper.readValue(json, JsonNode.class));
		} catch (IOException e) {
			throw new UncheckedIOException("Stored JSON text is not parseable", e);
		}
	}

	private byte[] sha256(String json) {
		try {
			return MessageDigest.getInstance(HASH_ALGORITHM)
					.digest(canonicalize(json).getBytes(StandardCharsets.UTF_8));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("Every Java platform must provide " + HASH_ALGORITHM, e);
		}
	}

	/** Bitcoin base58 alphabet; each leading zero byte becomes a leading '1'. */
	static String base58btc(byte[] bytes) {
		StringBuilder out = new StringBuilder();
		BigInteger value = new BigInteger(1, bytes);
		while (value.signum() > 0) {
			BigInteger[] quotientAndRemainder = value.divideAndRemainder(BASE58_RADIX);
			out.append(BASE58_ALPHABET.charAt(quotientAndRemainder[1].intValue()));
			value = quotientAndRemainder[0];
		}
		for (int i = 0; i < bytes.length && bytes[i] == 0; i++) {
			out.append(BASE58_ALPHABET.charAt(0));
		}
		return out.reverse().toString();
	}
}
