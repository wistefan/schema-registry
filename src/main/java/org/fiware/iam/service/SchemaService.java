package org.fiware.iam.service;

import io.micronaut.data.exceptions.DataAccessException;
import io.micronaut.data.model.Page;
import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.transaction.annotation.ReadOnly;
import io.micronaut.transaction.annotation.Transactional;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.fiware.iam.exception.ConflictException;
import org.fiware.iam.exception.InvalidContentException;
import org.fiware.iam.exception.MetadataNotFoundException;
import org.fiware.iam.exception.RevisionNotFoundException;
import org.fiware.iam.exception.SchemaNotFoundException;
import org.fiware.iam.persistence.PageRequests;
import org.fiware.iam.persistence.RevisionMetadataEntity;
import org.fiware.iam.persistence.RevisionMetadataRepository;
import org.fiware.iam.persistence.SchemaEntity;
import org.fiware.iam.persistence.SchemaRepository;
import org.fiware.iam.persistence.SchemaRevisionEntity;
import org.fiware.iam.persistence.SchemaRevisionRepository;
import org.fiware.iam.persistence.SqlStates;

/**
 * Schemas, revisions and metadata with content-hash IDs. Writes on an existing schema lock its row first,
 * so concurrent writers serialise. Duplicates raise {@link org.fiware.iam.exception.ConflictException}.
 */
@Singleton
public class SchemaService {

	private static final int FIRST_REVISION_NUMBER = 1;
	private static final String SCHEMA_DOCUMENT = "schema";
	private static final String METADATA_DOCUMENT = "metadata";
	// Postgres unique_violation; only reached when a concurrent insert wins the race past the explicit checks.
	private static final Set<String> UNIQUE_VIOLATION = Set.of("23505");

	private final SchemaRepository schemaRepository;
	private final SchemaRevisionRepository revisionRepository;
	private final RevisionMetadataRepository metadataRepository;
	private final IdGenerator idGenerator;
	private final JsonMapper jsonMapper;
	private final Clock clock;

	public SchemaService(SchemaRepository schemaRepository, SchemaRevisionRepository revisionRepository,
			RevisionMetadataRepository metadataRepository, IdGenerator idGenerator, JsonMapper jsonMapper,
			Clock clock) {
		this.schemaRepository = schemaRepository;
		this.revisionRepository = revisionRepository;
		this.metadataRepository = metadataRepository;
		this.idGenerator = idGenerator;
		this.jsonMapper = jsonMapper;
		this.clock = clock;
	}

	/** IDs assigned by a write; {@code metadataIds} follow the order of the submitted metadata. */
	public record CreatedRevision(String schemaId, String revisionId, List<String> metadataIds) {
	}

	/** Stored JSON text and the content-hash ID derived from it. */
	private record Document(String id, String text) {
	}

	/** Creates a schema whose first revision is {@code schema}; {@code metadata} may be null. */
	@Transactional
	public CreatedRevision create(JsonNode schema, List<JsonNode> metadata) {
		String schemaText = toSchemaText(schema);
		List<Document> metadataDocuments = toMetadataDocuments(metadata);
		// The schema ID and the first revision ID are two encodings of the same digest.
		byte[] digest = idGenerator.digest(schemaText);
		String schemaId = IdGenerator.schemaId(digest);
		if (schemaRepository.existsById(schemaId)) {
			throw schemaConflict(schemaId);
		}
		Document revision = new Document(IdGenerator.hexId(digest), schemaText);
		Instant now = now();
		try {
			schemaRepository.save(new SchemaEntity(schemaId, now, now));
			return insertRevision(schemaId, FIRST_REVISION_NUMBER, revision, metadataDocuments, now);
		} catch (DataAccessException e) {
			throw translateUniqueViolation(e, schemaConflict(schemaId));
		}
	}

	/** Adds {@code schema} as the next revision; fails with a conflict if any revision has the same content. */
	@Transactional
	public CreatedRevision addRevision(String schemaId, JsonNode schema, List<JsonNode> metadata) {
		String schemaText = toSchemaText(schema);
		List<Document> metadataDocuments = toMetadataDocuments(metadata);
		Document revision = new Document(idGenerator.revisionId(schemaText), schemaText);
		SchemaEntity locked = lockSchema(schemaId);
		if (revisionRepository.existsBySchemaIdAndRevisionId(schemaId, revision.id())) {
			throw revisionConflict(schemaId, revision.id());
		}
		int revisionNumber = revisionRepository.findFirstBySchemaIdOrderByRevisionNumberDesc(schemaId)
				.map(latest -> latest.revisionNumber() + 1)
				.orElse(FIRST_REVISION_NUMBER);
		Instant now = now();
		try {
			CreatedRevision created = insertRevision(schemaId, revisionNumber, revision, metadataDocuments, now);
			touch(locked, now);
			return created;
		} catch (DataAccessException e) {
			throw translateUniqueViolation(e, revisionConflict(schemaId, revision.id()));
		}
	}

	/** Deletes the schema with all revisions and metadata. */
	@Transactional
	public void delete(String schemaId) {
		if (!schemaRepository.existsById(schemaId)) {
			throw new SchemaNotFoundException(schemaId);
		}
		schemaRepository.deleteById(schemaId);
	}

	/** Attaches a metadata document to a revision and returns its ID. */
	@Transactional
	public String addMetadata(String schemaId, String revisionId, JsonNode metadata) {
		Document document = toMetadataDocument(metadata);
		SchemaEntity locked = lockSchema(schemaId);
		SchemaRevisionEntity revision = findRevision(schemaId, revisionId);
		if (metadataRepository.existsByRevisionPkAndMetadataId(revision.pk(), document.id())) {
			throw metadataConflict(revisionId, document.id());
		}
		Instant now = now();
		try {
			insertMetadata(revision.pk(), document, now);
		} catch (DataAccessException e) {
			throw translateUniqueViolation(e, metadataConflict(revisionId, document.id()));
		}
		touch(locked, now);
		return document.id();
	}

	/** Removes a metadata document from a revision. */
	@Transactional
	public void deleteMetadata(String schemaId, String revisionId, String metadataId) {
		SchemaEntity locked = lockSchema(schemaId);
		SchemaRevisionEntity revision = findRevision(schemaId, revisionId);
		RevisionMetadataEntity metadata = metadataRepository.findByRevisionPkAndMetadataId(revision.pk(), metadataId)
				.orElseThrow(() -> new MetadataNotFoundException(schemaId, revisionId, metadataId));
		metadataRepository.delete(metadata);
		touch(locked, now());
	}

	/** Schema IDs on EBSI's 1-based page {@code pageAfter}. */
	@ReadOnly
	public Page<String> listSchemaIds(int pageAfter, int pageSize) {
		return schemaRepository.findAll(PageRequests.ebsiPage(pageAfter, pageSize, PageRequests.SCHEMA_ORDER))
				.map(SchemaEntity::id);
	}

	/** Content of the latest revision. */
	@ReadOnly
	public JsonNode getLatestRevision(String schemaId) {
		return revisionRepository.findFirstBySchemaIdOrderByRevisionNumberDesc(schemaId)
				.map(revision -> parse(revision.content()))
				.orElseThrow(() -> new SchemaNotFoundException(schemaId));
	}

	/** Revision IDs of the schema in revision order, on EBSI's 1-based page {@code pageAfter}. */
	@ReadOnly
	public Page<String> listRevisionIds(String schemaId, int pageAfter, int pageSize) {
		if (!schemaRepository.existsById(schemaId)) {
			throw new SchemaNotFoundException(schemaId);
		}
		return revisionRepository
				.findBySchemaId(schemaId, PageRequests.ebsiPage(pageAfter, pageSize, PageRequests.REVISION_ORDER))
				.map(SchemaRevisionEntity::revisionId);
	}

	/** Content of one revision. */
	@ReadOnly
	public JsonNode getRevision(String schemaId, String revisionId) {
		return parse(findRevision(schemaId, revisionId).content());
	}

	/** Metadata IDs of the revision in insertion order, on EBSI's 1-based page {@code pageAfter}. */
	@ReadOnly
	public Page<String> listMetadataIds(String schemaId, String revisionId, int pageAfter, int pageSize) {
		SchemaRevisionEntity revision = findRevision(schemaId, revisionId);
		return metadataRepository
				.findByRevisionPk(revision.pk(),
						PageRequests.ebsiPage(pageAfter, pageSize, PageRequests.METADATA_ORDER))
				.map(RevisionMetadataEntity::metadataId);
	}

	/** Content of one metadata document. */
	@ReadOnly
	public JsonNode getMetadata(String schemaId, String revisionId, String metadataId) {
		SchemaRevisionEntity revision = findRevision(schemaId, revisionId);
		return metadataRepository.findByRevisionPkAndMetadataId(revision.pk(), metadataId)
				.map(metadata -> parse(metadata.content()))
				.orElseThrow(() -> new MetadataNotFoundException(schemaId, revisionId, metadataId));
	}

	private CreatedRevision insertRevision(String schemaId, int revisionNumber, Document revision,
			List<Document> metadata, Instant now) {
		Long revisionPk = revisionRepository.save(
				new SchemaRevisionEntity(null, revision.id(), schemaId, revisionNumber, revision.text(), now)).pk();
		metadata.forEach(document -> insertMetadata(revisionPk, document, now));
		return new CreatedRevision(schemaId, revision.id(), metadata.stream().map(Document::id).toList());
	}

	private void insertMetadata(Long revisionPk, Document document, Instant now) {
		metadataRepository.save(new RevisionMetadataEntity(null, document.id(), revisionPk, document.text(), now));
	}

	private SchemaEntity lockSchema(String schemaId) {
		return schemaRepository.findByIdForUpdate(schemaId).orElseThrow(() -> new SchemaNotFoundException(schemaId));
	}

	private SchemaRevisionEntity findRevision(String schemaId, String revisionId) {
		return revisionRepository.findBySchemaIdAndRevisionId(schemaId, revisionId).orElseThrow(() ->
				schemaRepository.existsById(schemaId)
						? new RevisionNotFoundException(schemaId, revisionId)
						: new SchemaNotFoundException(schemaId));
	}

	private void touch(SchemaEntity schema, Instant now) {
		schemaRepository.update(new SchemaEntity(schema.id(), schema.createdAt(), now));
	}

	private String toSchemaText(JsonNode schema) {
		JsonContentValidator.validateNonEmptyObject(schema, SCHEMA_DOCUMENT);
		return serialize(schema);
	}

	private Document toMetadataDocument(JsonNode metadata) {
		JsonContentValidator.validateObject(metadata, METADATA_DOCUMENT);
		String text = serialize(metadata);
		return new Document(idGenerator.metadataId(text), text);
	}

	// The same document twice in one request would collide on its ID within the new revision.
	private List<Document> toMetadataDocuments(List<JsonNode> metadata) {
		if (metadata == null) {
			return List.of();
		}
		List<Document> documents = new ArrayList<>();
		Set<String> ids = new HashSet<>();
		for (JsonNode node : metadata) {
			Document document = toMetadataDocument(node);
			if (!ids.add(document.id())) {
				throw new InvalidContentException("Metadata %s is given more than once.".formatted(document.id()));
			}
			documents.add(document);
		}
		return documents;
	}

	// IDs are derived from this one text, and it is what jsonb stores, so both always agree.
	private String serialize(JsonNode node) {
		try {
			return jsonMapper.writeValueAsString(node);
		} catch (IOException e) {
			throw new UncheckedIOException("Validated JSON could not be serialised", e);
		}
	}

	private JsonNode parse(String content) {
		try {
			return jsonMapper.readValue(content, JsonNode.class);
		} catch (IOException e) {
			throw new UncheckedIOException("Stored JSON could not be parsed", e);
		}
	}

	// Postgres keeps microseconds; truncating keeps in-memory and stored timestamps equal.
	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	private static RuntimeException translateUniqueViolation(DataAccessException e, ConflictException conflict) {
		return SqlStates.anyIn(e, UNIQUE_VIOLATION) ? conflict : e;
	}

	private static ConflictException schemaConflict(String schemaId) {
		return new ConflictException(("Schema %s already exists: its first revision has the same content. "
				+ "Use PUT /schema/%s to add a revision to it.").formatted(schemaId, schemaId));
	}

	private static ConflictException revisionConflict(String schemaId, String revisionId) {
		return new ConflictException("Revision %s already exists in schema %s.".formatted(revisionId, schemaId));
	}

	private static ConflictException metadataConflict(String revisionId, String metadataId) {
		return new ConflictException("Metadata %s already exists in revision %s.".formatted(metadataId, revisionId));
	}
}
