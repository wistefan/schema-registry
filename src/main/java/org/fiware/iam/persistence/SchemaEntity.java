package org.fiware.iam.persistence;

import io.micronaut.data.annotation.Id;
import io.micronaut.data.annotation.MappedEntity;
import java.time.Instant;

/** A registered schema; its content lives in {@link SchemaRevisionEntity} rows. */
@MappedEntity("schema")
public record SchemaEntity(@Id String id, Instant createdAt, Instant updatedAt) {
}
