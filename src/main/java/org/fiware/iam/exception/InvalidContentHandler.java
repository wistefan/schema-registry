package org.fiware.iam.exception;

import io.micronaut.http.HttpStatus;
import io.micronaut.http.server.exceptions.response.ErrorResponseProcessor;
import jakarta.inject.Singleton;

/** JSON content that cannot be hashed or stored as sent is answered with HTTP 400. */
@Singleton
public class InvalidContentHandler extends ProblemExceptionHandler<InvalidContentException> {

	public InvalidContentHandler(ErrorResponseProcessor<?> errorResponseProcessor) {
		super(errorResponseProcessor, HttpStatus.BAD_REQUEST);
	}
}
