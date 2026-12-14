package org.fiware.iam.persistence;

import io.micronaut.data.jdbc.annotation.JdbcRepository;
import io.micronaut.data.model.query.builder.sql.Dialect;
import io.micronaut.data.repository.PageableRepository;
import java.util.Optional;

/** Schemas. Deleting one cascades to its revisions and their metadata. */
@JdbcRepository(dialect = Dialect.POSTGRES)
public interface SchemaRepository extends PageableRepository<SchemaEntity, String> {

	/** Locks the schema row ({@code SELECT ... FOR UPDATE}); must run inside a transaction. */
	Optional<SchemaEntity> findByIdForUpdate(String id);
}
