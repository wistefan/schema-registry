package org.fiware.iam.exception;

/** The requested metadata does not exist in its revision. */
public class MetadataNotFoundException extends NotFoundException {

	public MetadataNotFoundException(String schemaId, String revisionId, String metadataId) {
		super("Metadata %s does not exist in revision %s of schema %s.".formatted(metadataId, revisionId, schemaId));
	}
}
