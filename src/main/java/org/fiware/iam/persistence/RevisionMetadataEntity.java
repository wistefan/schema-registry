package org.fiware.iam.persistence;

import io.micronaut.core.annotation.Nullable;
import io.micronaut.data.annotation.GeneratedValue;
import io.micronaut.data.annotation.Id;
import io.micronaut.data.annotation.MappedEntity;
import io.micronaut.data.annotation.MappedProperty;
import io.micronaut.data.annotation.TypeDef;
import io.micronaut.data.model.DataType;
import java.time.Instant;

/** A metadata document attached to a revision. {@code metadataId} is the content hash, unique per revision. */
@MappedEntity("revision_metadata")
public record RevisionMetadataEntity(
		@Id @GeneratedValue @Nullable Long pk,
		@MappedProperty(ID_COLUMN) String metadataId,
		Long revisionPk,
		@TypeDef(type = DataType.JSON) String content,
		Instant createdAt) {

	// Named apart from the column so finders like ...AndMetadataId do not resolve to the @Id property.
	private static final String ID_COLUMN = "id";
}
