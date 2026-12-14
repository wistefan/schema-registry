package org.fiware.iam.exception;

import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.server.exceptions.ExceptionHandler;
import io.micronaut.http.server.exceptions.response.ErrorContext;
import io.micronaut.http.server.exceptions.response.ErrorResponseProcessor;

/** Maps an exception to a problem response with a fixed status and the exception message as detail. */
public abstract class ProblemExceptionHandler<T extends Throwable> implements ExceptionHandler<T, HttpResponse<?>> {

	private final ErrorResponseProcessor<?> errorResponseProcessor;
	private final HttpStatus status;

	protected ProblemExceptionHandler(ErrorResponseProcessor<?> errorResponseProcessor, HttpStatus status) {
		this.errorResponseProcessor = errorResponseProcessor;
		this.status = status;
	}

	@Override
	public HttpResponse<?> handle(HttpRequest request, T exception) {
		return problem(request, exception, status, exception.getMessage());
	}

	/** Builds a problem response; a null {@code detail} leaves it out. */
	protected HttpResponse<?> problem(HttpRequest<?> request, T exception, HttpStatus status, String detail) {
		ErrorContext.Builder context = ErrorContext.builder(request).cause(exception);
		if (detail != null) {
			context.errorMessage(detail);
		}
		return errorResponseProcessor.processResponse(context.build(), HttpResponse.status(status));
	}
}
