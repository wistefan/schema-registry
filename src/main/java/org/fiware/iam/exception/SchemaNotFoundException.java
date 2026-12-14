package org.fiware.iam.exception;

/** The requested schema does not exist. */
public class SchemaNotFoundException extends NotFoundException {

	public SchemaNotFoundException(String schemaId) {
		super("Schema %s does not exist.".formatted(schemaId));
	}
}
