package org.fiware.iam.exception;

/** The request cannot be processed as sent (HTTP 400). */
public class InvalidRequestException extends RuntimeException {

	public InvalidRequestException(String message) {
		super(message);
	}
}
