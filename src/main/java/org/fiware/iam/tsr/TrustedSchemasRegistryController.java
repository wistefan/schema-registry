package org.fiware.iam.tsr;

import io.micronaut.data.model.Page;
import io.micronaut.http.annotation.Controller;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import org.fiware.iam.service.SchemaService;
import org.fiware.iam.tsr.api.SchemasApi;
import org.fiware.iam.tsr.model.MetadataList;
import org.fiware.iam.tsr.model.MetadataListItem;
import org.fiware.iam.tsr.model.RevisionList;
import org.fiware.iam.tsr.model.RevisionListItem;
import org.fiware.iam.tsr.model.SchemaList;
import org.fiware.iam.tsr.model.SchemaListItem;

/** EBSI TSR v3 read API; documents are returned exactly as stored, list links are absolute. */
@Controller
@ExecuteOn(TaskExecutors.BLOCKING)
public class TrustedSchemasRegistryController implements SchemasApi {

	private final SchemaService schemaService;
	private final TsrUrls tsrUrls;

	public TrustedSchemasRegistryController(SchemaService schemaService, TsrUrls tsrUrls) {
		this.schemaService = schemaService;
		this.tsrUrls = tsrUrls;
	}

	@Override
	public SchemaList getSchemas(Integer pageAfter, Integer pageSize) {
		String baseUrl = tsrUrls.currentBaseUrl();
		Page<String> page = schemaService.listSchemaIds(pageAfter, pageSize);
		PageLinks paging = PageLinks.of(TsrUrls.schemasUrl(baseUrl), pageAfter, pageSize, page.getTotalSize());
		return new SchemaList(paging.self(),
				page.getContent().stream()
						.map(schemaId -> new SchemaListItem(schemaId, TsrUrls.schemaUrl(baseUrl, schemaId)))
						.toList(),
				paging.total(), paging.pageSize(), paging.links());
	}

	@Override
	public JsonNode getSchema(String schemaId) {
		return schemaService.getLatestRevision(schemaId);
	}

	@Override
	public RevisionList getSchemaRevisions(String schemaId, Integer pageAfter, Integer pageSize) {
		String baseUrl = tsrUrls.currentBaseUrl();
		Page<String> page = schemaService.listRevisionIds(schemaId, pageAfter, pageSize);
		PageLinks paging = PageLinks.of(TsrUrls.revisionsUrl(baseUrl, schemaId), pageAfter, pageSize,
				page.getTotalSize());
		return new RevisionList(paging.self(),
				page.getContent().stream()
						.map(revisionId -> new RevisionListItem(revisionId,
								TsrUrls.revisionUrl(baseUrl, schemaId, revisionId)))
						.toList(),
				paging.total(), paging.pageSize(), paging.links());
	}

	@Override
	public JsonNode getSchemaRevision(String schemaId, String schemaRevisionId) {
		return schemaService.getRevision(schemaId, schemaRevisionId);
	}

	@Override
	public MetadataList getSchemaRevisionMetadataList(String schemaId, String schemaRevisionId, Integer pageAfter,
			Integer pageSize) {
		String baseUrl = tsrUrls.currentBaseUrl();
		Page<String> page = schemaService.listMetadataIds(schemaId, schemaRevisionId, pageAfter, pageSize);
		PageLinks paging = PageLinks.of(TsrUrls.metadataListUrl(baseUrl, schemaId, schemaRevisionId), pageAfter,
				pageSize, page.getTotalSize());
		return new MetadataList(paging.self(),
				page.getContent().stream()
						.map(metadataId -> new MetadataListItem(metadataId,
								TsrUrls.metadataUrl(baseUrl, schemaId, schemaRevisionId, metadataId)))
						.toList(),
				paging.total(), paging.pageSize(), paging.links());
	}

	@Override
	public JsonNode getSchemaRevisionMetadata(String schemaId, String schemaRevisionId, String metadataId) {
		return schemaService.getMetadata(schemaId, schemaRevisionId, metadataId);
	}
}
