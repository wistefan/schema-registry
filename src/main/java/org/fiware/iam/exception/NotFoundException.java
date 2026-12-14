package org.fiware.iam.exception;

/** A referenced schema, revision or metadata document does not exist (HTTP 404). */
public abstract class NotFoundException extends RuntimeException {

	protected NotFoundException(String message) {
		super(message);
	}
}
