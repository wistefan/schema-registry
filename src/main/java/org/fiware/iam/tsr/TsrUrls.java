package org.fiware.iam.tsr;

import io.micronaut.context.annotation.Context;
import io.micronaut.context.annotation.Value;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.context.ServerRequestContext;
import io.micronaut.http.server.util.HttpHostResolver;
import java.net.URI;
import org.fiware.iam.exception.InvalidRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Absolute URLs of TSR resources. The origin is {@code registry.base-url} when set, else the request's host
 * (honouring forwarded headers), so links stay valid behind a reverse proxy.
 */
// Eager, so an invalid registry.base-url fails the startup instead of every request.
@Context
public class TsrUrls {

	/** Path prefix of the EBSI TSR v3 API. */
	public static final String API_PATH = "/trusted-schemas-registry/v3";
	private static final String SCHEMAS_PATH = API_PATH + "/schemas";
	private static final String REVISIONS_SEGMENT = "/revisions";
	private static final String METADATA_SEGMENT = "/metadata";
	private static final String TRAILING_SLASHES = "/+$";
	private static final Logger LOGGER = LoggerFactory.getLogger(TsrUrls.class);

	private final String configuredBaseUrl;
	private final HttpHostResolver hostResolver;

	public TsrUrls(@Value("${registry.base-url:}") String configuredBaseUrl, HttpHostResolver hostResolver) {
		this.configuredBaseUrl = configuredBaseUrl.strip().replaceFirst(TRAILING_SLASHES, "");
		this.hostResolver = hostResolver;
		if (!this.configuredBaseUrl.isEmpty() && !isAbsoluteUri(this.configuredBaseUrl)) {
			throw new ConfigurationException(
					"registry.base-url is not an absolute URL: " + this.configuredBaseUrl);
		}
		if (this.configuredBaseUrl.isEmpty()) {
			LOGGER.warn("registry.base-url is not set: links and Location headers follow the client-supplied Host "
					+ "and forwarded headers. Set it in production.");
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

	/** {@link #baseUrl} of the HTTP request being handled on this thread. */
	public String currentBaseUrl() {
		return baseUrl(ServerRequestContext.currentRequest()
				.orElseThrow(() -> new IllegalStateException("No current HTTP request.")));
	}

	/** URI of a schema in the TSR read API, below a base URL obtained from {@link #baseUrl}. */
	public static URI schemaUri(String baseUrl, String schemaId) {
		return URI.create(schemaUrl(baseUrl, schemaId));
	}

	/** URL of the schema collection. */
	public static String schemasUrl(String baseUrl) {
		return baseUrl + SCHEMAS_PATH;
	}

	/** URL of a schema, i.e. of its latest revision. */
	public static String schemaUrl(String baseUrl, String schemaId) {
		return schemasUrl(baseUrl) + "/" + schemaId;
	}

	/** URL of the revision collection of a schema. */
	public static String revisionsUrl(String baseUrl, String schemaId) {
		return schemaUrl(baseUrl, schemaId) + REVISIONS_SEGMENT;
	}

	/** URL of a schema revision. */
	public static String revisionUrl(String baseUrl, String schemaId, String revisionId) {
		return revisionsUrl(baseUrl, schemaId) + "/" + revisionId;
	}

	/** URL of the metadata collection of a schema revision. */
	public static String metadataListUrl(String baseUrl, String schemaId, String revisionId) {
		return revisionUrl(baseUrl, schemaId, revisionId) + METADATA_SEGMENT;
	}

	/** URL of a metadata document of a schema revision. */
	public static String metadataUrl(String baseUrl, String schemaId, String revisionId, String metadataId) {
		return metadataListUrl(baseUrl, schemaId, revisionId) + "/" + metadataId;
	}

	private static boolean isAbsoluteUri(String url) {
		try {
			return URI.create(url).isAbsolute();
		} catch (IllegalArgumentException e) {
			return false;
		}
	}
}
