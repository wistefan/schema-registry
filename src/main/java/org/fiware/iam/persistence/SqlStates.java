package org.fiware.iam.persistence;

import java.sql.SQLException;
import java.util.Set;

/** Inspects the SQLStates in a cause chain, e.g. of a {@code DataAccessException} wrapping a driver error. */
public final class SqlStates {

	private SqlStates() {
	}

	/** Whether any {@link SQLException} in the cause chain of {@code throwable} has one of {@code states}. */
	public static boolean anyIn(Throwable throwable, Set<String> states) {
		for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
			if (cause instanceof SQLException sql && states.contains(sql.getSQLState())) {
				return true;
			}
		}
		return false;
	}
}
