package org.fiware.iam.exception;

import io.micronaut.core.annotation.Nullable;
import io.micronaut.serde.annotation.Serdeable;

/** RFC 7807 problem details body; {@code detail} is omitted when null. */
@Serdeable
public record Problem(String type, String title, int status, @Nullable String detail) {

	/** Problem type for errors fully described by their HTTP status. */
	public static final String ABOUT_BLANK = "about:blank";
}
