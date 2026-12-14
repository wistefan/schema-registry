package org.fiware.iam.management;

import io.micronaut.http.HttpResponse;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.context.ServerRequestContext;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import org.fiware.iam.management.api.SchemaApi;
import org.fiware.iam.management.model.MetadataCreated;
import org.fiware.iam.management.model.SchemaCreated;
import org.fiware.iam.management.model.SchemaRequest;
import org.fiware.iam.service.SchemaService;
import org.fiware.iam.service.SchemaService.CreatedRevision;
import org.fiware.iam.tsr.TsrUrls;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Management API: writes go to {@link SchemaService}; created schemas are located by their TSR URL.
 * Served only on {@code registry.management.port}, apart from the public TSR API. Every change is logged at INFO.
 */
@Controller(port = "${registry.management.port}")
@ExecuteOn(TaskExecutors.BLOCKING)
public class SchemaManagementController implements SchemaApi {

	// The API has no authentication, so the log is the only trace of who changed or deleted what.
	private static final Logger AUDIT = LoggerFactory.getLogger(SchemaManagementController.class);
	private static final String UNKNOWN_CLIENT = "unknown";

	private final SchemaService schemaService;
	private final TsrUrls tsrUrls;

	public SchemaManagementController(SchemaService schemaService, TsrUrls tsrUrls) {
		this.schemaService = schemaService;
		this.tsrUrls = tsrUrls;
	}

	@Override
	public HttpResponse<SchemaCreated> createSchema(SchemaRequest schemaRequest) {
		// Resolved before the write, so a bad host is rejected instead of failing the response of a committed create.
		String baseUrl = tsrUrls.currentBaseUrl();
		CreatedRevision created = schemaService.create(schemaRequest.getSchema(), schemaRequest.getMetadata());
		AUDIT.info("Created schema {} with revision {} and metadata {} (client {})", created.schemaId(),
				created.revisionId(), created.metadataIds(), client());
		return HttpResponse.created(toSchemaCreated(created), TsrUrls.schemaUri(baseUrl, created.schemaId()));
	}

	@Override
	public SchemaCreated updateSchema(String schemaId, SchemaRequest schemaRequest) {
		CreatedRevision created =
				schemaService.addRevision(schemaId, schemaRequest.getSchema(), schemaRequest.getMetadata());
		AUDIT.info("Added revision {} with metadata {} to schema {} (client {})", created.revisionId(),
				created.metadataIds(), schemaId, client());
		return toSchemaCreated(created);
	}

	@Override
	public HttpResponse<Void> deleteSchema(String schemaId) {
		schemaService.delete(schemaId);
		AUDIT.info("Deleted schema {} with all revisions and metadata (client {})", schemaId, client());
		return HttpResponse.noContent();
	}

	@Override
	public HttpResponse<MetadataCreated> addSchemaRevisionMetadata(String schemaId, String schemaRevisionId,
			JsonNode body) {
		String metadataId = schemaService.addMetadata(schemaId, schemaRevisionId, body);
		AUDIT.info("Attached metadata {} to revision {} of schema {} (client {})", metadataId, schemaRevisionId,
				schemaId, client());
		return HttpResponse.created(new MetadataCreated(metadataId));
	}

	@Override
	public HttpResponse<Void> deleteSchemaRevisionMetadata(String schemaId, String schemaRevisionId,
			String metadataId) {
		schemaService.deleteMetadata(schemaId, schemaRevisionId, metadataId);
		AUDIT.info("Removed metadata {} from revision {} of schema {} (client {})", metadataId, schemaRevisionId,
				schemaId, client());
		return HttpResponse.noContent();
	}

	private static String client() {
		return ServerRequestContext.currentRequest()
				.map(request -> request.getRemoteAddress().toString())
				.orElse(UNKNOWN_CLIENT);
	}

	private static SchemaCreated toSchemaCreated(CreatedRevision created) {
		return new SchemaCreated(created.schemaId(), created.revisionId(), created.metadataIds());
	}
}
