package org.fiware.iam.exception;

/** The requested revision does not exist in its schema. */
public class RevisionNotFoundException extends NotFoundException {

	public RevisionNotFoundException(String schemaId, String revisionId) {
		super("Revision %s does not exist in schema %s.".formatted(revisionId, schemaId));
	}
}
