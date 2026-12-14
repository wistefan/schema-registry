package org.fiware.iam.persistence;

import io.micronaut.data.jdbc.annotation.JdbcRepository;
import io.micronaut.data.model.Page;
import io.micronaut.data.model.Pageable;
import io.micronaut.data.model.query.builder.sql.Dialect;
import io.micronaut.data.repository.CrudRepository;
import java.util.Optional;

/** Schema revisions, keyed by schema and content hash. */
@JdbcRepository(dialect = Dialect.POSTGRES)
public interface SchemaRevisionRepository extends CrudRepository<SchemaRevisionEntity, Long> {

	/** Pass {@link PageRequests#REVISION_ORDER} as sort for stable paging. */
	Page<SchemaRevisionEntity> findBySchemaId(String schemaId, Pageable pageable);

	/** The revision with the highest revision number. */
	Optional<SchemaRevisionEntity> findFirstBySchemaIdOrderByRevisionNumberDesc(String schemaId);

	/** Scoped to the schema, because revision IDs are content hashes unique only per schema. */
	Optional<SchemaRevisionEntity> findBySchemaIdAndRevisionId(String schemaId, String revisionId);

	/** Duplicate-revision check within one schema. */
	boolean existsBySchemaIdAndRevisionId(String schemaId, String revisionId);
}
