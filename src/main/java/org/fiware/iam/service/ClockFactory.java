package org.fiware.iam.service;

import io.micronaut.context.annotation.Factory;
import jakarta.inject.Singleton;
import java.time.Clock;

/** Provides the UTC system clock as a bean, so tests can replace it with a fixed one. */
@Factory
public class ClockFactory {

	/** Clock that write timestamps are taken from. */
	@Singleton
	public Clock clock() {
		return Clock.systemUTC();
	}
}
