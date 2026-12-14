package org.fiware.iam.exception;

/** The resource to create already exists (HTTP 409). */
public class ConflictException extends RuntimeException {

	public ConflictException(String message) {
		super(message);
	}
}
