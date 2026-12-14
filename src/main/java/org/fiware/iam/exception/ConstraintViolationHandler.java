package org.fiware.iam.exception;

import io.micronaut.context.annotation.Replaces;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.server.exceptions.response.ErrorResponseProcessor;
import io.micronaut.validation.exceptions.ConstraintExceptionHandler;
import jakarta.inject.Singleton;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/** Bean validation failures (path patterns, required fields) are answered with HTTP 400 naming each field. */
@Singleton
@Replaces(ConstraintExceptionHandler.class)
public class ConstraintViolationHandler extends ProblemExceptionHandler<ConstraintViolationException> {

	private static final String DETAIL_SEPARATOR = "; ";
	// Generated parameter names that differ from the query names clients send (api/trusted-schemas-registry.yaml).
	private static final Map<String, String> WIRE_NAMES = Map.of(
			"pageAfter", "page[after]",
			"pageSize", "page[size]");

	public ConstraintViolationHandler(ErrorResponseProcessor<?> errorResponseProcessor) {
		super(errorResponseProcessor, HttpStatus.BAD_REQUEST);
	}

	@Override
	public HttpResponse<?> handle(HttpRequest request, ConstraintViolationException exception) {
		String detail = exception.getConstraintViolations().stream()
				.map(ConstraintViolationHandler::describe)
				.sorted()
				.collect(Collectors.joining(DETAIL_SEPARATOR));
		return problem(request, exception, HttpStatus.BAD_REQUEST, detail);
	}

	// The leaf node is the parameter or property name; the method prefix of the path means nothing to clients.
	private static String describe(ConstraintViolation<?> violation) {
		String field = StreamSupport.stream(violation.getPropertyPath().spliterator(), false)
				.reduce((first, second) -> second)
				.map(Path.Node::getName)
				.map(name -> WIRE_NAMES.getOrDefault(name, name))
				.orElse("request");
		return field + " " + violation.getMessage();
	}
}
