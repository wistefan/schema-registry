package org.fiware.iam.tsr;

import io.micronaut.context.annotation.Context;
import io.micronaut.context.annotation.Value;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.server.util.HttpHostResolver;
import java.net.URI;
import org.fiware.iam.exception.InvalidRequestException;

/**
 * Absolute URLs of TSR resources. The origin is {@code registry.base-url} when set, else the request's host
 * (honouring forwarded headers), so links stay valid behind a reverse proxy.
 */
// Eager, so an invalid registry.base-url fails the startup instead of every request.
@Context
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
		if (!this.configuredBaseUrl.isEmpty() && !isAbsoluteUri(this.configuredBaseUrl)) {
			throw new ConfigurationException(
					"registry.base-url is not an absolute URL: " + this.configuredBaseUrl);
		}
	}

	/**
	 * Origin (scheme, host, optional prefix) without trailing slash that TSR paths are appended to.
	 * Throws {@link InvalidRequestException} when the request's host headers do not form a valid URL.
	 */
	public String baseUrl(HttpRequest<?> request) {
		if (!configuredBaseUrl.isEmpty()) {
			return configuredBaseUrl;
		}
		String resolved = hostResolver.resolve(request);
		if (!isAbsoluteUri(resolved)) {
			throw new InvalidRequestException("The request host does not form a valid URL: " + resolved);
		}
		return resolved;
	}

	/** URI of a schema in the TSR read API, below a base URL obtained from {@link #baseUrl}. */
	public static URI schemaUri(String baseUrl, String schemaId) {
		return URI.create(baseUrl + SCHEMAS_PATH + schemaId);
	}

	private static boolean isAbsoluteUri(String url) {
		try {
			return URI.create(url).isAbsolute();
		} catch (IllegalArgumentException e) {
			return false;
		}
	}
}
