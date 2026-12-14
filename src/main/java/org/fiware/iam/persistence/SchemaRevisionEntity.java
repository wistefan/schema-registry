package org.fiware.iam.persistence;

import io.micronaut.core.annotation.Nullable;
import io.micronaut.data.annotation.GeneratedValue;
import io.micronaut.data.annotation.Id;
import io.micronaut.data.annotation.MappedEntity;
import io.micronaut.data.annotation.MappedProperty;
import io.micronaut.data.annotation.TypeDef;
import io.micronaut.data.model.DataType;
import java.time.Instant;

/** One revision of a schema. {@code revisionId} is the content hash, unique per schema; {@code pk} is internal. */
@MappedEntity("schema_revision")
public record SchemaRevisionEntity(
		@Id @GeneratedValue @Nullable Long pk,
		@MappedProperty(ID_COLUMN) String revisionId,
		String schemaId,
		int revisionNumber,
		@TypeDef(type = DataType.JSON) String content,
		Instant createdAt) {

	// Named apart from the column so finders like ...AndRevisionId do not resolve to the @Id property.
	private static final String ID_COLUMN = "id";
}
