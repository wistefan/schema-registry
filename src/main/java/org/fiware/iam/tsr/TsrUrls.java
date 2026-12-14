package org.fiware.iam.tsr;

import io.micronaut.context.BeanProvider;
import io.micronaut.context.annotation.Context;
import io.micronaut.context.annotation.Value;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.context.ServerRequestContext;
import io.micronaut.http.server.util.HttpHostResolver;
import io.micronaut.runtime.server.EmbeddedServer;
import jakarta.inject.Inject;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.function.IntSupplier;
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
	private final int managementPort;
	private final IntSupplier tsrPort;

	/** The TSR port is read from the server lazily, because it is only known once it is bound. */
	@Inject
	public TsrUrls(@Value("${registry.base-url:}") String configuredBaseUrl, HttpHostResolver hostResolver,
			@Value("${registry.management.port}") int managementPort, BeanProvider<EmbeddedServer> server) {
		this(configuredBaseUrl, hostResolver, managementPort, () -> server.get().getPort());
	}

	TsrUrls(String configuredBaseUrl, HttpHostResolver hostResolver, int managementPort, IntSupplier tsrPort) {
		this.configuredBaseUrl = configuredBaseUrl.strip().replaceFirst(TRAILING_SLASHES, "");
		this.hostResolver = hostResolver;
		this.managementPort = managementPort;
		this.tsrPort = tsrPort;
		if (!this.configuredBaseUrl.isEmpty() && !isAbsoluteUri(this.configuredBaseUrl)) {
			throw new ConfigurationException(
					"registry.base-url must be an absolute URL with scheme and host, e.g. https://tsr.example.org, "
								+ "but is: " + this.configuredBaseUrl);
		}
		if (this.configuredBaseUrl.isEmpty()) {
			LOGGER.warn("registry.base-url is not set: links and Location headers are built from the client-supplied "
					+ "Host and forwarded headers. In production, set registry.base-url (env REGISTRY_BASE_URL) to the "
					+ "public origin of the TSR API, e.g. https://tsr.example.org.");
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
			throw invalidHost(resolved);
		}
		return onTsrPort(request, URI.create(resolved));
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

	// A client calling the management listener directly names its port in Host; TSR URLs must name the TSR port.
	private String onTsrPort(HttpRequest<?> request, URI resolved) {
		if (resolved.getPort() != managementPort || request.getServerAddress().getPort() != managementPort) {
			return resolved.toString();
		}
		try {
			return new URI(resolved.getScheme(), resolved.getUserInfo(), resolved.getHost(), tsrPort.getAsInt(),
					resolved.getPath(), null, null).toString();
		} catch (URISyntaxException e) {
			throw invalidHost(resolved);
		}
	}

	private static InvalidRequestException invalidHost(Object resolved) {
		return new InvalidRequestException("The request's Host or forwarded headers do not form a valid URL: "
				+ resolved + ". Send a valid Host header, or ask the operator to set registry.base-url.");
	}

	private static boolean isAbsoluteUri(String url) {
		try {
			return URI.create(url).isAbsolute();
		} catch (IllegalArgumentException e) {
			return false;
		}
	}
}
