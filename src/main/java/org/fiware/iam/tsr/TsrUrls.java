package org.fiware.iam.tsr;

import io.micronaut.context.annotation.Value;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.server.util.HttpHostResolver;
import jakarta.inject.Singleton;

/**
 * Absolute URLs of TSR resources. The origin is {@code registry.base-url} when set, else the request's host
 * (honouring forwarded headers), so links stay valid behind a reverse proxy.
 */
@Singleton
public class TsrUrls {

	/** Path prefix of the EBSI TSR v3 API. */
	public static final String API_PATH = "/trusted-schemas-registry/v3";
	private static final String SCHEMAS_PATH = API_PATH + "/schemas/";
	private static final String TRAILING_SLASHES = "/+$";

	private final String configuredBaseUrl;
	private final HttpHostResolver hostResolver;

	public TsrUrls(@Value("${registry.base-url:}") String configuredBaseUrl, HttpHostResolver hostResolver) {
		this.configuredBaseUrl = configuredBaseUrl.strip().replaceFirst(TRAILING_SLASHES, "");
		this.hostResolver = hostResolver;
	}

	/** Origin (scheme, host, optional prefix) without trailing slash that TSR paths are appended to. */
	public String baseUrl(HttpRequest<?> request) {
		return configuredBaseUrl.isEmpty() ? hostResolver.resolve(request) : configuredBaseUrl;
	}

	/** URL of a schema in the TSR read API. */
	public String schemaUrl(HttpRequest<?> request, String schemaId) {
		return baseUrl(request) + SCHEMAS_PATH + schemaId;
	}
}
