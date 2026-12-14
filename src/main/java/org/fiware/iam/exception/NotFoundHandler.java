package org.fiware.iam.exception;

import io.micronaut.http.HttpStatus;
import io.micronaut.http.server.exceptions.response.ErrorResponseProcessor;
import jakarta.inject.Singleton;

/** A missing schema, revision or metadata document is answered with HTTP 404. */
@Singleton
public class NotFoundHandler extends ProblemExceptionHandler<NotFoundException> {

	public NotFoundHandler(ErrorResponseProcessor<?> errorResponseProcessor) {
		super(errorResponseProcessor, HttpStatus.NOT_FOUND);
	}
}
