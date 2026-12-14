package org.fiware.iam.management;

import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.context.ServerRequestContext;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import java.net.URI;
import org.fiware.iam.management.api.SchemaApi;
import org.fiware.iam.management.model.MetadataCreated;
import org.fiware.iam.management.model.SchemaCreated;
import org.fiware.iam.management.model.SchemaRequest;
import org.fiware.iam.service.SchemaService;
import org.fiware.iam.service.SchemaService.CreatedRevision;
import org.fiware.iam.tsr.TsrUrls;

/** Management API: writes go to {@link SchemaService}; created schemas are located by their TSR URL. */
@Controller
@ExecuteOn(TaskExecutors.BLOCKING)
public class SchemaManagementController implements SchemaApi {

	private final SchemaService schemaService;
	private final TsrUrls tsrUrls;

	public SchemaManagementController(SchemaService schemaService, TsrUrls tsrUrls) {
		this.schemaService = schemaService;
		this.tsrUrls = tsrUrls;
	}

	@Override
	public HttpResponse<SchemaCreated> createSchema(SchemaRequest schemaRequest) {
		CreatedRevision created = schemaService.create(schemaRequest.getSchema(), schemaRequest.getMetadata());
		HttpRequest<?> request = ServerRequestContext.currentRequest()
				.orElseThrow(() -> new IllegalStateException("No current HTTP request."));
		return HttpResponse.created(toSchemaCreated(created),
				URI.create(tsrUrls.schemaUrl(request, created.schemaId())));
	}

	@Override
	public SchemaCreated updateSchema(String schemaId, SchemaRequest schemaRequest) {
		return toSchemaCreated(
				schemaService.addRevision(schemaId, schemaRequest.getSchema(), schemaRequest.getMetadata()));
	}

	@Override
	public HttpResponse<Void> deleteSchema(String schemaId) {
		schemaService.delete(schemaId);
		return HttpResponse.noContent();
	}

	@Override
	public HttpResponse<MetadataCreated> addSchemaRevisionMetadata(String schemaId, String schemaRevisionId,
			JsonNode body) {
		return HttpResponse.created(new MetadataCreated(schemaService.addMetadata(schemaId, schemaRevisionId, body)));
	}

	@Override
	public HttpResponse<Void> deleteSchemaRevisionMetadata(String schemaId, String schemaRevisionId,
			String metadataId) {
		schemaService.deleteMetadata(schemaId, schemaRevisionId, metadataId);
		return HttpResponse.noContent();
	}

	private static SchemaCreated toSchemaCreated(CreatedRevision created) {
		return new SchemaCreated(created.schemaId(), created.revisionId(), created.metadataIds());
	}
}
