package org.fiware.iam.exception;

import io.micronaut.context.annotation.Replaces;
import io.micronaut.core.convert.exceptions.ConversionErrorException;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.server.exceptions.response.ErrorResponseProcessor;
import jakarta.inject.Singleton;

/** Request values of the wrong type (e.g. {@code page[after]=first}) are answered with HTTP 400 naming the parameter. */
@Singleton
@Replaces(io.micronaut.http.server.exceptions.ConversionErrorHandler.class)
public class ConversionErrorHandler extends ProblemExceptionHandler<ConversionErrorException> {

	public ConversionErrorHandler(ErrorResponseProcessor<?> errorResponseProcessor) {
		super(errorResponseProcessor, HttpStatus.BAD_REQUEST);
	}

	@Override
	public HttpResponse<?> handle(HttpRequest request, ConversionErrorException exception) {
		String parameter = ParameterNames.wireName(exception.getArgument().getName());
		String value = exception.getConversionError().getOriginalValue().map(original -> ": " + original).orElse("");
		return problem(request, exception, HttpStatus.BAD_REQUEST, parameter + " has an invalid value" + value);
	}
}
