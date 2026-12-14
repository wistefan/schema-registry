package org.fiware.iam.exception;

import io.micronaut.data.exceptions.DataAccessException;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.server.exceptions.response.ErrorResponseProcessor;
import jakarta.inject.Singleton;
import java.util.Set;
import org.fiware.iam.persistence.SqlStates;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Backstop for jsonb input Postgres rejects although validation let it pass: answered with HTTP 400.
 * Every other database failure stays an HTTP 500 without detail.
 */
@Singleton
public class DataExceptionHandler extends ProblemExceptionHandler<DataAccessException> {

	private static final Logger LOGGER = LoggerFactory.getLogger(DataExceptionHandler.class);

	// untranslatable_character, invalid_text_representation, numeric_value_out_of_range
	private static final Set<String> INVALID_INPUT_STATES = Set.of("22P05", "22P02", "22003");
	private static final String INVALID_INPUT_DETAIL = "The database rejected the submitted JSON content. Check it "
			+ "for \\u0000 characters, unpaired surrogates and numbers outside the PostgreSQL numeric range.";

	public DataExceptionHandler(ErrorResponseProcessor<?> errorResponseProcessor) {
		super(errorResponseProcessor, HttpStatus.BAD_REQUEST);
	}

	@Override
	public HttpResponse<?> handle(HttpRequest request, DataAccessException exception) {
		if (SqlStates.anyIn(exception, INVALID_INPUT_STATES)) {
			LOGGER.warn("Database rejected submitted content: {}", exception.getMessage());
			return problem(request, exception, HttpStatus.BAD_REQUEST, INVALID_INPUT_DETAIL);
		}
		LOGGER.error("Database access failed.", exception);
		return problem(request, exception, HttpStatus.INTERNAL_SERVER_ERROR, null);
	}
}
