package org.fiware.iam.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.test.annotation.MockBean;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.fiware.iam.PostgresTestBase;
import org.fiware.iam.exception.ConflictException;
import org.fiware.iam.exception.InvalidContentException;
import org.fiware.iam.exception.MetadataNotFoundException;
import org.fiware.iam.exception.RevisionNotFoundException;
import org.fiware.iam.exception.SchemaNotFoundException;
import org.fiware.iam.persistence.RevisionMetadataRepository;
import org.fiware.iam.persistence.SchemaEntity;
import org.fiware.iam.persistence.SchemaRepository;
import org.fiware.iam.persistence.SchemaRevisionEntity;
import org.fiware.iam.persistence.SchemaRevisionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

@MicronautTest(transactional = false)
class SchemaServiceIT extends PostgresTestBase {

	private static final String SCHEMA_A = "{\"type\":\"object\",\"title\":\"A\"}";
	private static final String SCHEMA_B = "{\"type\":\"object\",\"title\":\"B\"}";
	private static final String SCHEMA_C = "{\"type\":\"object\",\"title\":\"C\"}";
	private static final String METADATA_1 = "{\"note\":\"one\"}";
	private static final String METADATA_2 = "{\"note\":\"two\"}";
	private static final String UNKNOWN_SCHEMA_ID = "zUnknown";
	private static final String UNKNOWN_HEX_ID = "0x" + "0".repeat(64);
	private static final String BIG_INTEGER = "9223372036854775807";
	private static final String LONG_DECIMAL = "1.234567890123456789012345";
	private static final int FIRST_PAGE = 1;
	private static final int MAX_PAGE_SIZE = 50;
	private static final int CONCURRENT_WRITERS = 8;
	// Nanosecond precision, so the tests also see the truncation to what Postgres stores.
	private static final Instant CREATED = Instant.parse("2026-01-01T10:00:00.123456789Z");
	private static final Instant UPDATED = Instant.parse("2026-02-01T10:00:00.987654321Z");

	@Inject
	SchemaService schemaService;

	@Inject
	SchemaRepository schemaRepository;

	@Inject
	SchemaRevisionRepository revisionRepository;

	@Inject
	RevisionMetadataRepository metadataRepository;

	@Inject
	JsonMapper jsonMapper;

	private final SettableClock clock = new SettableClock();

	@MockBean(Clock.class)
	Clock clock() {
		return clock;
	}

	@BeforeEach
	void cleanDatabase() {
		schemaRepository.deleteAll();
		clock.set(CREATED);
	}

	@Test
	void createStoresFirstRevisionAndMetadata() {
		SchemaService.CreatedRevision created =
				schemaService.create(json(SCHEMA_A), List.of(json(METADATA_1), json(METADATA_2)));

		assertEquals(List.of(created.schemaId()), schemaService.listSchemaIds(FIRST_PAGE, MAX_PAGE_SIZE).getContent());
		assertEquals(json(SCHEMA_A), schemaService.getLatestRevision(created.schemaId()));
		assertEquals(json(SCHEMA_A), schemaService.getRevision(created.schemaId(), created.revisionId()));
		assertEquals(created.metadataIds(),
				schemaService.listMetadataIds(created.schemaId(), created.revisionId(), FIRST_PAGE, MAX_PAGE_SIZE)
						.getContent());
		assertEquals(json(METADATA_2), schemaService.getMetadata(created.schemaId(), created.revisionId(),
				created.metadataIds().get(1)));
		assertEquals(new SchemaEntity(created.schemaId(), micros(CREATED), micros(CREATED)),
				schemaRepository.findById(created.schemaId()).orElseThrow());
	}

	@Test
	void createRejectsExistingSchema() {
		schemaService.create(json(SCHEMA_A), null);
		assertThrows(ConflictException.class, () -> schemaService.create(json(SCHEMA_A), null));
	}

	@Test
	void createRejectsRepeatedMetadata() {
		assertThrows(InvalidContentException.class,
				() -> schemaService.create(json(SCHEMA_A), List.of(json(METADATA_1), json(METADATA_1))));
		assertEquals(0, schemaRepository.count());
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "[]", "\"text\""})
	void createRejectsInvalidSchemaBody(String body) {
		assertThrows(InvalidContentException.class, () -> schemaService.create(json(body), null));
	}

	@Test
	void addRevisionAppendsAndBecomesLatest() {
		SchemaService.CreatedRevision first = schemaService.create(json(SCHEMA_A), null);
		clock.set(UPDATED);

		SchemaService.CreatedRevision second = schemaService.addRevision(first.schemaId(), json(SCHEMA_B), null);

		assertEquals(first.schemaId(), second.schemaId());
		assertEquals(List.of(first.revisionId(), second.revisionId()),
				schemaService.listRevisionIds(first.schemaId(), FIRST_PAGE, MAX_PAGE_SIZE).getContent());
		assertEquals(json(SCHEMA_B), schemaService.getLatestRevision(first.schemaId()));
		SchemaRevisionEntity latest =
				revisionRepository.findFirstBySchemaIdOrderByRevisionNumberDesc(first.schemaId()).orElseThrow();
		assertEquals(2, latest.revisionNumber());
		assertEquals(micros(UPDATED), latest.createdAt());
		assertEquals(new SchemaEntity(first.schemaId(), micros(CREATED), micros(UPDATED)),
				schemaRepository.findById(first.schemaId()).orElseThrow());
	}

	static Stream<Arguments> duplicateRevisionHistories() {
		return Stream.of(
				Arguments.of(List.of(SCHEMA_A), SCHEMA_A),
				Arguments.of(List.of(SCHEMA_A, SCHEMA_B), SCHEMA_A),
				Arguments.of(List.of(SCHEMA_A, SCHEMA_B), SCHEMA_B),
				// Differs from the latest revision only beyond double precision, so its ID is the same.
				Arguments.of(List.of("{\"n\":9007199254740992}"), "{\"n\":9007199254740993}"));
	}

	@ParameterizedTest
	@MethodSource("duplicateRevisionHistories")
	void addRevisionRejectsContentAlreadyInSchema(List<String> history, String duplicate) {
		String schemaId = schemaService.create(json(history.getFirst()), null).schemaId();
		history.stream().skip(1).forEach(revision -> schemaService.addRevision(schemaId, json(revision), null));

		assertThrows(ConflictException.class, () -> schemaService.addRevision(schemaId, json(duplicate), null));
		assertEquals(history.size(), schemaService.listRevisionIds(schemaId, FIRST_PAGE, MAX_PAGE_SIZE).getTotalSize());
	}

	@Test
	void sameContentMayBeRevisionOfOneSchemaAndFirstRevisionOfAnother() {
		String schemaA = schemaService.create(json(SCHEMA_A), null).schemaId();
		SchemaService.CreatedRevision revisionOfA = schemaService.addRevision(schemaA, json(SCHEMA_C), null);

		SchemaService.CreatedRevision schemaC = schemaService.create(json(SCHEMA_C), null);

		assertNotEquals(schemaA, schemaC.schemaId());
		assertEquals(revisionOfA.revisionId(), schemaC.revisionId());
	}

	@Test
	void concurrentAddRevisionsGetConsecutiveNumbers() throws Exception {
		String schemaId = schemaService.create(json(SCHEMA_A), null).schemaId();
		CountDownLatch start = new CountDownLatch(1);
		List<Callable<SchemaService.CreatedRevision>> writers = IntStream.range(0, CONCURRENT_WRITERS)
				.<Callable<SchemaService.CreatedRevision>>mapToObj(i -> () -> {
					start.await();
					return schemaService.addRevision(schemaId, json("{\"writer\":%d}".formatted(i)), null);
				})
				.toList();

		try (ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_WRITERS)) {
			List<Future<SchemaService.CreatedRevision>> results = writers.stream().map(executor::submit).toList();
			start.countDown();
			for (Future<SchemaService.CreatedRevision> result : results) {
				result.get();
			}
		}

		List<Integer> revisionNumbers = schemaService.listRevisionIds(schemaId, FIRST_PAGE, MAX_PAGE_SIZE).getContent()
				.stream()
				.map(revisionId -> revisionRepository.findBySchemaIdAndRevisionId(schemaId, revisionId).orElseThrow()
						.revisionNumber())
				.toList();
		assertEquals(IntStream.rangeClosed(1, CONCURRENT_WRITERS + 1).boxed().toList(), revisionNumbers);
	}

	@Test
	void concurrentCreatesOfSameSchemaYieldOneSchemaAndConflicts() throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		Callable<SchemaService.CreatedRevision> writer = () -> {
			start.await();
			return schemaService.create(json(SCHEMA_A), null);
		};

		int succeeded = 0;
		try (ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_WRITERS)) {
			List<Future<SchemaService.CreatedRevision>> results = IntStream.range(0, CONCURRENT_WRITERS)
					.mapToObj(i -> executor.submit(writer))
					.toList();
			start.countDown();
			for (Future<SchemaService.CreatedRevision> result : results) {
				try {
					result.get();
					succeeded++;
				} catch (ExecutionException e) {
					assertInstanceOf(ConflictException.class, e.getCause());
				}
			}
		}

		assertEquals(1, succeeded);
		assertEquals(1, schemaRepository.count());
	}

	@Test
	void deleteCascadesToRevisionsAndMetadata() {
		String schemaId = schemaService.create(json(SCHEMA_A), List.of(json(METADATA_1))).schemaId();
		schemaService.addRevision(schemaId, json(SCHEMA_B), List.of(json(METADATA_2)));

		schemaService.delete(schemaId);

		assertEquals(0, revisionRepository.count());
		assertEquals(0, metadataRepository.count());
		assertThrows(SchemaNotFoundException.class, () -> schemaService.getLatestRevision(schemaId));
		assertThrows(SchemaNotFoundException.class, () -> schemaService.delete(schemaId));
	}

	@Test
	void addAndDeleteMetadata() {
		SchemaService.CreatedRevision created = schemaService.create(json(SCHEMA_A), List.of(json(METADATA_1)));
		String schemaId = created.schemaId();
		String revisionId = created.revisionId();

		String metadataId = schemaService.addMetadata(schemaId, revisionId, json(METADATA_2));
		assertThrows(ConflictException.class, () -> schemaService.addMetadata(schemaId, revisionId, json(METADATA_2)));
		assertEquals(List.of(created.metadataIds().getFirst(), metadataId),
				schemaService.listMetadataIds(schemaId, revisionId, FIRST_PAGE, MAX_PAGE_SIZE).getContent());

		schemaService.deleteMetadata(schemaId, revisionId, metadataId);
		assertThrows(MetadataNotFoundException.class, () -> schemaService.getMetadata(schemaId, revisionId, metadataId));
		assertThrows(MetadataNotFoundException.class,
				() -> schemaService.deleteMetadata(schemaId, revisionId, metadataId));
	}

	@Test
	void missingParentsRaiseTheMatchingNotFound() {
		String schemaId = schemaService.create(json(SCHEMA_A), null).schemaId();

		assertThrows(SchemaNotFoundException.class, () -> schemaService.addRevision(UNKNOWN_SCHEMA_ID, json(SCHEMA_B), null));
		assertThrows(SchemaNotFoundException.class,
				() -> schemaService.listRevisionIds(UNKNOWN_SCHEMA_ID, FIRST_PAGE, MAX_PAGE_SIZE));
		assertThrows(SchemaNotFoundException.class, () -> schemaService.getRevision(UNKNOWN_SCHEMA_ID, UNKNOWN_HEX_ID));
		assertThrows(RevisionNotFoundException.class, () -> schemaService.getRevision(schemaId, UNKNOWN_HEX_ID));
		assertThrows(RevisionNotFoundException.class,
				() -> schemaService.addMetadata(schemaId, UNKNOWN_HEX_ID, json(METADATA_1)));
	}

	@Test
	void numbersAreStoredExactly() {
		String schema = "{\"big\":%s,\"decimal\":%s}".formatted(BIG_INTEGER, LONG_DECIMAL);
		String schemaId = schemaService.create(json(schema), null).schemaId();

		JsonNode stored = schemaService.getLatestRevision(schemaId);

		assertEquals(BIG_INTEGER, stored.get("big").getNumberValue().toString());
		assertEquals(LONG_DECIMAL, stored.get("decimal").getNumberValue().toString());
	}

	// Largest digit counts jsonb's plain notation may print and the stored document still parses.
	@ParameterizedTest
	@ValueSource(strings = {"1E-999", "-1E-999", "1.5E-998"})
	void numbersAtTheStoredDigitLimitReadBack(String number) {
		String schemaId = schemaService.create(json("{\"n\":%s}".formatted(number)), null).schemaId();

		BigDecimal stored = (BigDecimal) schemaService.getLatestRevision(schemaId).get("n").getNumberValue();

		assertEquals(0, new BigDecimal(number).compareTo(stored));
	}

	private JsonNode json(String text) {
		try {
			return jsonMapper.readValue(text, JsonNode.class);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static Instant micros(Instant instant) {
		return instant.truncatedTo(ChronoUnit.MICROS);
	}

	/** Clock whose instant the test sets. */
	private static final class SettableClock extends Clock {

		private volatile Instant instant;

		void set(Instant instant) {
			this.instant = instant;
		}

		@Override
		public Instant instant() {
			return instant;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			throw new UnsupportedOperationException();
		}
	}
}
