package org.fiware.iam;

import io.micronaut.core.io.socket.SocketUtils;
import io.micronaut.test.support.TestPropertyProvider;
import java.util.Map;
import org.junit.jupiter.api.TestInstance;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Points the Micronaut context at a Testcontainers Postgres shared by all test classes of the JVM,
 * and gives each context a free management port.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public abstract class PostgresTestBase implements TestPropertyProvider {

	private static final String POSTGRES_IMAGE = "postgres:17-alpine";

	// Started once and reaped by Testcontainers' Ryuk when the JVM exits.
	private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(POSTGRES_IMAGE);

	static {
		POSTGRES.start();
	}

	/** Management port of this test's context, see {@code registry.management.port}. */
	protected final int managementPort = SocketUtils.findAvailableTcpPort();

	@Override
	public Map<String, String> getProperties() {
		return Map.of(
				"datasources.default.url", POSTGRES.getJdbcUrl(),
				"datasources.default.username", POSTGRES.getUsername(),
				"datasources.default.password", POSTGRES.getPassword(),
				"registry.management.port", String.valueOf(managementPort));
	}
}
