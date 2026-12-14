package org.fiware.iam.exception;

import io.micronaut.http.HttpStatus;
import io.micronaut.http.server.exceptions.response.ErrorResponseProcessor;
import jakarta.inject.Singleton;

/** An already existing resource is answered with HTTP 409. */
@Singleton
public class ConflictHandler extends ProblemExceptionHandler<ConflictException> {

	public ConflictHandler(ErrorResponseProcessor<?> errorResponseProcessor) {
		super(errorResponseProcessor, HttpStatus.CONFLICT);
	}
}
