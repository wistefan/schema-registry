package org.fiware.iam.exception;

import io.micronaut.http.HttpStatus;
import io.micronaut.http.server.exceptions.response.ErrorResponseProcessor;
import jakarta.inject.Singleton;

/** Requests that cannot be processed as sent, e.g. unstorable JSON content, are answered with HTTP 400. */
@Singleton
public class InvalidRequestHandler extends ProblemExceptionHandler<InvalidRequestException> {

	public InvalidRequestHandler(ErrorResponseProcessor<?> errorResponseProcessor) {
		super(errorResponseProcessor, HttpStatus.BAD_REQUEST);
	}
}
