package org.fiware.iam;

import io.micronaut.runtime.Micronaut;

/** Entry point of the EBSI Trusted Schemas Registry service. */
public class Application {

	/** Starts the Micronaut application context and the HTTP server. */
	public static void main(String[] args) {
		Micronaut.run(Application.class, args);
	}
}
