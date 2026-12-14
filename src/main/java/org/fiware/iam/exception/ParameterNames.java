package org.fiware.iam.exception;

import java.util.Map;

/** Maps generated Java parameter names to the query names clients send, so error details name the latter. */
final class ParameterNames {

	// Generated parameter names that differ from their query names (api/trusted-schemas-registry.yaml).
	private static final Map<String, String> WIRE_NAMES = Map.of(
			"pageAfter", "page[after]",
			"pageSize", "page[size]");

	private ParameterNames() {
	}

	/** The name a client uses for this parameter; unmapped names are returned unchanged. */
	static String wireName(String javaName) {
		return WIRE_NAMES.getOrDefault(javaName, javaName);
	}
}
