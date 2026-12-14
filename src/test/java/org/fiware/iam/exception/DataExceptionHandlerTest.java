package org.fiware.iam.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.micronaut.data.exceptions.DataAccessException;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MediaType;
import java.sql.SQLException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DataExceptionHandlerTest {

	private final DataExceptionHandler handler = new DataExceptionHandler(new ProblemErrorResponseProcessor());

	@ParameterizedTest(name = "SQLState {0} -> {1}")
	@CsvSource({
			"22P05, BAD_REQUEST",
			"22P02, BAD_REQUEST",
			"22003, BAD_REQUEST",
			"08006, INTERNAL_SERVER_ERROR",
			"23505, INTERNAL_SERVER_ERROR"})
	void sqlStateSelectsStatusAndServerErrorsCarryNoDetail(String sqlState, HttpStatus expected) {
		DataAccessException exception = new DataAccessException("Database failure.",
				new SQLException("driver message", sqlState));

		HttpResponse<?> response = handler.handle(HttpRequest.POST("/schema", ""), exception);

		assertEquals(expected, response.getStatus());
		assertEquals(MediaType.APPLICATION_JSON_PROBLEM_TYPE, response.getContentType().orElseThrow());
		Problem problem = (Problem) response.body();
		assertEquals(Problem.ABOUT_BLANK, problem.type());
		assertEquals(expected.getCode(), problem.status());
		assertEquals(expected.getReason(), problem.title());
		if (expected == HttpStatus.BAD_REQUEST) {
			assertNotNull(problem.detail());
		} else {
			assertNull(problem.detail());
		}
	}
}
