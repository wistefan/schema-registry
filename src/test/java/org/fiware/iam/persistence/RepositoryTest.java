package org.fiware.iam.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.micronaut.data.exceptions.DataAccessException;
import io.micronaut.data.model.Page;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import io.micronaut.transaction.TransactionOperations;
import jakarta.inject.Inject;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.fiware.iam.PostgresTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@MicronautTest(transactional = false)
class RepositoryTest extends PostgresTestBase {

	private static final String SCHEMA_ID = "zSchemaA";
	private static final String OTHER_SCHEMA_ID = "zSchemaB";
	private static final String REVISION_ID = "0xrevision";
	private static final String METADATA_ID = "0xmetadata";
	// Written in jsonb output form (normalised whitespace and key order) so round trips compare equal.
	private static final String CONTENT = "{\"type\": \"object\", \"title\": \"Test\"}";
	private static final String JSON_OBJECT_TYPE = "object";
	// Postgres lock_not_available, raised by NOWAIT when another transaction holds the row lock.
	private static final String LOCK_NOT_AVAILABLE = "55P03";
	private static final String DATASOURCE_URL = "datasources.default.url";
	private static final String DATASOURCE_USERNAME = "datasources.default.username";
	private static final String DATASOURCE_PASSWORD = "datasources.default.password";
	private static final int PAGE_SIZE = 3;
	// More rows than fit on one page, with a partial last page.
	private static final int ROW_COUNT = PAGE_SIZE * 2 + 1;
	private static final int FIRST_PAGE = 1;
	private static final int FIRST_REVISION = 1;
	// Postgres stores microseconds, so truncate to keep round-tripped values comparable.
	private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);

	@Inject
	SchemaRepository schemaRepository;

	@Inject
	SchemaRevisionRepository revisionRepository;

	@Inject
	RevisionMetadataRepository metadataRepository;

	@Inject
	TransactionOperations<Connection> transactions;

	@BeforeEach
	void cleanDatabase() {
		schemaRepository.deleteAll();
	}

	@Test
	void savesAndLoadsSchemaWithRevisionAndMetadata() {
		SchemaEntity schema = schemaRepository.save(new SchemaEntity(SCHEMA_ID, NOW, NOW));
		SchemaRevisionEntity revision = saveRevision(SCHEMA_ID, REVISION_ID, FIRST_REVISION);
		RevisionMetadataEntity metadata = saveMetadata(revision.pk(), METADATA_ID);

		assertEquals(schema, schemaRepository.findById(SCHEMA_ID).orElseThrow());
		assertEquals(revision, revisionRepository.findBySchemaIdAndRevisionId(SCHEMA_ID, REVISION_ID).orElseThrow());
		assertEquals(metadata, metadataRepository.findByRevisionPkAndMetadataId(revision.pk(), METADATA_ID).orElseThrow());
		assertTrue(revisionRepository.existsBySchemaIdAndRevisionId(SCHEMA_ID, REVISION_ID));
		assertTrue(metadataRepository.existsByRevisionPkAndMetadataId(revision.pk(), METADATA_ID));
	}

	@Test
	void updatesSchemaTimestamp() {
		schemaRepository.save(new SchemaEntity(SCHEMA_ID, NOW, NOW));
		Instant later = NOW.plusSeconds(1);

		schemaRepository.update(new SchemaEntity(SCHEMA_ID, NOW, later));

		assertEquals(later, schemaRepository.findById(SCHEMA_ID).orElseThrow().updatedAt());
	}

	@Test
	void storesContentAsJsonbObject() {
		schemaRepository.save(new SchemaEntity(SCHEMA_ID, NOW, NOW));
		SchemaRevisionEntity revision = saveRevision(SCHEMA_ID, REVISION_ID, FIRST_REVISION);
		RevisionMetadataEntity metadata = saveMetadata(revision.pk(), METADATA_ID);

		// A plain round trip would also pass if the String were double-encoded as a JSON string literal.
		assertEquals(JSON_OBJECT_TYPE, jsonbTypeOf("schema_revision", revision.pk()));
		assertEquals(JSON_OBJECT_TYPE, jsonbTypeOf("revision_metadata", metadata.pk()));
	}

	@Test
	void deletingSchemaCascadesToRevisionsAndMetadata() {
		schemaRepository.save(new SchemaEntity(SCHEMA_ID, NOW, NOW));
		SchemaRevisionEntity revision = saveRevision(SCHEMA_ID, REVISION_ID, FIRST_REVISION);
		RevisionMetadataEntity metadata = saveMetadata(revision.pk(), METADATA_ID);

		schemaRepository.deleteById(SCHEMA_ID);

		assertFalse(revisionRepository.existsById(revision.pk()));
		assertFalse(metadataRepository.existsById(metadata.pk()));
	}

	@Test
	void deletingRevisionCascadesToMetadata() {
		schemaRepository.save(new SchemaEntity(SCHEMA_ID, NOW, NOW));
		SchemaRevisionEntity revision = saveRevision(SCHEMA_ID, REVISION_ID, FIRST_REVISION);
		RevisionMetadataEntity metadata = saveMetadata(revision.pk(), METADATA_ID);

		revisionRepository.deleteById(revision.pk());

		assertFalse(metadataRepository.existsById(metadata.pk()));
		assertTrue(schemaRepository.existsById(SCHEMA_ID));
	}

	@Test
	void findsLatestRevision() {
		schemaRepository.save(new SchemaEntity(SCHEMA_ID, NOW, NOW));
		int revisions = 3;
		IntStream.rangeClosed(FIRST_REVISION, revisions)
				.forEach(n -> saveRevision(SCHEMA_ID, REVISION_ID + n, n));

		SchemaRevisionEntity latest = revisionRepository.findFirstBySchemaIdOrderByRevisionNumberDesc(SCHEMA_ID)
				.orElseThrow();

		assertEquals(revisions, latest.revisionNumber());
		assertEquals(REVISION_ID + revisions, latest.revisionId());
	}

	@Test
	void storesSameRevisionContentUnderTwoSchemas() {
		schemaRepository.save(new SchemaEntity(SCHEMA_ID, NOW, NOW));
		schemaRepository.save(new SchemaEntity(OTHER_SCHEMA_ID, NOW, NOW));
		saveRevision(SCHEMA_ID, REVISION_ID, FIRST_REVISION);
		saveRevision(OTHER_SCHEMA_ID, REVISION_ID, FIRST_REVISION);

		assertTrue(revisionRepository.findBySchemaIdAndRevisionId(SCHEMA_ID, REVISION_ID).isPresent());
		assertTrue(revisionRepository.findBySchemaIdAndRevisionId(OTHER_SCHEMA_ID, REVISION_ID).isPresent());
	}

	@Test
	void rejectsDuplicateRevisionIdWithinSchema() {
		schemaRepository.save(new SchemaEntity(SCHEMA_ID, NOW, NOW));
		saveRevision(SCHEMA_ID, REVISION_ID, FIRST_REVISION);

		assertThrows(DataAccessException.class, () -> saveRevision(SCHEMA_ID, REVISION_ID, FIRST_REVISION + 1));
	}

	@Test
	void locksSchemaForUpdate() {
		schemaRepository.save(new SchemaEntity(SCHEMA_ID, NOW, NOW));

		SQLException competing = transactions.executeWrite(status -> {
			assertTrue(schemaRepository.findByIdForUpdate(SCHEMA_ID).isPresent());
			return assertThrows(SQLException.class, this::lockSchemaFromSecondConnection);
		});

		assertEquals(LOCK_NOT_AVAILABLE, competing.getSQLState());
	}

	static Stream<Arguments> pagedFinders() {
		return Stream.of(
				Arguments.of("schemas", (PagedFixture) test -> test.schemaPages()),
				Arguments.of("revisions", (PagedFixture) test -> test.revisionPages()),
				Arguments.of("metadata", (PagedFixture) test -> test.metadataPages()));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("pagedFinders")
	void walksAllPagesExactlyOnceInOrder(String name, PagedFixture fixture) {
		Paged paged = fixture.prepare(this);

		List<String> walked = new ArrayList<>();
		Page<String> page = paged.page().apply(FIRST_PAGE);
		walked.addAll(page.getContent());
		for (int p = FIRST_PAGE + 1; p <= page.getTotalPages(); p++) {
			walked.addAll(paged.page().apply(p).getContent());
		}

		assertEquals(paged.expected(), walked);
		assertEquals(paged.expected().size(), page.getTotalSize());
	}

	/** Inserts more rows than fit on one page, all with the same created_at, and returns how to page them. */
	interface PagedFixture {
		Paged prepare(RepositoryTest test);
	}

	record Paged(List<String> expected, IntFunction<Page<String>> page) {
	}

	private Paged schemaPages() {
		// Inserted in reverse so that only the explicit id tiebreaker can yield ascending order.
		List<String> ids = IntStream.range(0, ROW_COUNT).mapToObj(i -> String.format("zSchema%02d", i)).toList();
		ids.reversed().forEach(id -> schemaRepository.save(new SchemaEntity(id, NOW, NOW)));
		return new Paged(ids, p -> schemaRepository
				.findAll(PageRequests.ebsiPage(p, PAGE_SIZE, PageRequests.SCHEMA_ORDER))
				.map(SchemaEntity::id));
	}

	private Paged revisionPages() {
		schemaRepository.save(new SchemaEntity(SCHEMA_ID, NOW, NOW));
		List<String> ids = IntStream.rangeClosed(FIRST_REVISION, ROW_COUNT).mapToObj(n -> REVISION_ID + n).toList();
		IntStream.iterate(ROW_COUNT, n -> n >= FIRST_REVISION, n -> n - 1)
				.forEach(n -> saveRevision(SCHEMA_ID, REVISION_ID + n, n));
		return new Paged(ids, p -> revisionRepository
				.findBySchemaId(SCHEMA_ID, PageRequests.ebsiPage(p, PAGE_SIZE, PageRequests.REVISION_ORDER))
				.map(SchemaRevisionEntity::revisionId));
	}

	private Paged metadataPages() {
		schemaRepository.save(new SchemaEntity(SCHEMA_ID, NOW, NOW));
		Long revisionPk = saveRevision(SCHEMA_ID, REVISION_ID, FIRST_REVISION).pk();
		List<String> ids = IntStream.range(0, ROW_COUNT).mapToObj(i -> METADATA_ID + i).toList();
		ids.forEach(id -> saveMetadata(revisionPk, id));
		return new Paged(ids, p -> metadataRepository
				.findByRevisionPk(revisionPk, PageRequests.ebsiPage(p, PAGE_SIZE, PageRequests.METADATA_ORDER))
				.map(RevisionMetadataEntity::metadataId));
	}

	private SchemaRevisionEntity saveRevision(String schemaId, String revisionId, int revisionNumber) {
		return revisionRepository.save(
				new SchemaRevisionEntity(null, revisionId, schemaId, revisionNumber, CONTENT, NOW));
	}

	private RevisionMetadataEntity saveMetadata(Long revisionPk, String metadataId) {
		return metadataRepository.save(new RevisionMetadataEntity(null, metadataId, revisionPk, CONTENT, NOW));
	}

	// Bypasses the Micronaut DataSource, which would hand back the caller's transactional connection.
	private void lockSchemaFromSecondConnection() throws SQLException {
		Map<String, String> properties = getProperties();
		try (Connection connection = DriverManager.getConnection(
						properties.get(DATASOURCE_URL),
						properties.get(DATASOURCE_USERNAME),
						properties.get(DATASOURCE_PASSWORD));
				PreparedStatement statement =
						connection.prepareStatement("SELECT 1 FROM schema WHERE id = ? FOR UPDATE NOWAIT")) {
			statement.setString(1, SCHEMA_ID);
			statement.executeQuery().close();
		}
	}

	private String jsonbTypeOf(String table, Long pk) {
		// table is a test constant, never user input
		String sql = "SELECT jsonb_typeof(content) FROM " + table + " WHERE pk = ?";
		return transactions.executeRead(status -> {
			try (PreparedStatement statement = status.getConnection().prepareStatement(sql)) {
				statement.setLong(1, pk);
				try (ResultSet result = statement.executeQuery()) {
					result.next();
					return result.getString(1);
				}
			} catch (SQLException e) {
				throw new IllegalStateException(e);
			}
		});
	}
}
