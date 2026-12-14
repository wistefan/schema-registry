package org.fiware.iam.exception;

import io.micronaut.http.HttpStatus;
import io.micronaut.http.MediaType;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.http.server.exceptions.response.Error;
import io.micronaut.http.server.exceptions.response.ErrorContext;
import io.micronaut.http.server.exceptions.response.ErrorResponseProcessor;
import jakarta.inject.Singleton;
import java.util.stream.Collectors;

/**
 * Renders every error response as {@code application/problem+json}, including those of Micronaut's built-in
 * handlers (unreadable bodies, conversion errors, unknown routes). Server errors carry no detail to avoid leaks.
 */
@Singleton
public class ProblemErrorResponseProcessor implements ErrorResponseProcessor<Problem> {

	private static final String DETAIL_SEPARATOR = "; ";

	@Override
	public MutableHttpResponse<Problem> processResponse(ErrorContext context, MutableHttpResponse<?> response) {
		HttpStatus status = response.getStatus();
		String detail = status.getCode() >= HttpStatus.INTERNAL_SERVER_ERROR.getCode() || !context.hasErrors()
				? null
				: context.getErrors().stream().map(Error::getMessage).collect(Collectors.joining(DETAIL_SEPARATOR));
		return response.contentType(MediaType.APPLICATION_JSON_PROBLEM_TYPE)
				.body(new Problem(Problem.ABOUT_BLANK, status.getReason(), status.getCode(), detail));
	}
}
