package org.fiware.iam.persistence;

import io.micronaut.data.jdbc.annotation.JdbcRepository;
import io.micronaut.data.model.Page;
import io.micronaut.data.model.Pageable;
import io.micronaut.data.model.query.builder.sql.Dialect;
import io.micronaut.data.repository.CrudRepository;
import java.util.Optional;

/** Revision metadata, keyed by the internal revision pk and content hash. */
@JdbcRepository(dialect = Dialect.POSTGRES)
public interface RevisionMetadataRepository extends CrudRepository<RevisionMetadataEntity, Long> {

	/** Pass {@link PageRequests#METADATA_ORDER} as sort for stable paging. */
	Page<RevisionMetadataEntity> findByRevisionPk(Long revisionPk, Pageable pageable);

	/** Scoped to the revision, because metadata IDs are content hashes unique only per revision. */
	Optional<RevisionMetadataEntity> findByRevisionPkAndMetadataId(Long revisionPk, String metadataId);

	/** Duplicate-metadata check within one revision. */
	boolean existsByRevisionPkAndMetadataId(Long revisionPk, String metadataId);
}
