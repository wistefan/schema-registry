package org.fiware.iam.exception;

/** A submitted JSON document cannot be hashed or stored as sent (HTTP 400). */
public class InvalidContentException extends InvalidRequestException {

	public InvalidContentException(String message) {
		super(message);
	}
}
