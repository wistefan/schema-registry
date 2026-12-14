# Implementation Plan: Implement EBSI Schema Registry

## Overview
Build a Micronaut 5 / Java 25 service that implements the read API of the EBSI Trusted Schemas Registry v3
(list/get schemas, revisions, revision metadata). It also adds an own management API for create/update/delete,
following FIWARE/trusted-issuers-list (contract-first OpenAPI specs in `api/`, generated server interfaces).
Data is stored in PostgreSQL. The service ships as a GraalVM native image with a minimal memory footprint.

Reference behaviour, observed on `https://api-pilot.ebsi.eu/trusted-schemas-registry/v3`:
- `GET /schemas?page[after]=1&page[size]=10` returns
  `{"self","items":[{"schemaId","href"}],"total","pageSize","links":{"first","prev","next","last"}}`.
  `page[after]` is a 1-based page number, and `prev`/`next` are clamped to the first and last page.
- `GET /schemas/{schemaId}` returns the raw JSON schema of the latest revision as `application/json`.
- `GET /schemas/{schemaId}/revisions` returns the same list shape, with items `{schemaRevisionId, href}`.
- `GET /schemas/{schemaId}/revisions/{schemaRevisionId}` returns the raw JSON schema of that revision.
- `GET /schemas/{schemaId}/revisions/{schemaRevisionId}/metadata` returns the same list shape, with items `{metadataId, href}`.
- `GET /schemas/{schemaId}/revisions/{schemaRevisionId}/metadata/{metadataId}` returns the raw metadata JSON.
- Errors are `application/problem+json`, for example `{"status":400,"title":"Bad Request","type":"about:blank","detail":"..."}`.
- IDs look like `schemaId = z<base58btc>` (a 32-byte hash) and `schemaRevisionId = 0x<64 hex>` (SHA-256).
- Contract-details and ABI endpoints are blockchain-only and **out of scope**.

Decisions, taken from the analysis and unopposed:
- The management API has no auth.
- Postgres is the only supported database.
- Flyway is used instead of Liquibase because it is lighter in native images.
- JSON goes through `micronaut-serde-jackson` because it needs no reflection.

## Steps

### Step 1: Project skeleton (Maven, Micronaut 5, Java 25, CI)
Create the buildable empty service.
- `pom.xml`:
  - Parent: `io.micronaut.platform:micronaut-parent` 5.2.x (latest).
  - Settings: `<jdk.version>`/`<release.version>` 25, `exec.mainClass=org.fiware.iam.Application`,
    `micronaut.runtime=netty`, `micronaut.aot.enabled=true`.
  - Dependencies: `micronaut-http-server-netty`, `micronaut-serde-jackson`, `micronaut-management`
    (health endpoint only), `logback-classic` (runtime), `micronaut-test-junit5` and `micronaut-http-client` (test).
  - Annotation processors: `micronaut-inject-java`, `micronaut-serde-processor`.
  - No Lombok and no jackson-databind.
- `src/main/java/org/fiware/iam/Application.java` with a one-line Javadoc.
- `src/main/resources/application.yaml`: app name, port 8080, health endpoint enabled.
- `src/main/resources/logback.xml`.
- `.gitignore` for Maven, IDE and `target/`.
- `.github/workflows/test.yaml`: set up Temurin 25, then run `mvn -B verify`.
- `src/test/java/org/fiware/iam/ApplicationTest.java`: `@MicronautTest` checks that the context starts and that
  `GET /health` returns 200.

Acceptance: `mvn clean verify` passes on JDK 25. The AGENTS.md build commands work as written.

### Step 2: OpenAPI specs and code generation
Write the API contracts and generate server interfaces and models from them.
- `api/trusted-schemas-registry.yaml` (OpenAPI 3.0.3, paths prefixed with `/trusted-schemas-registry/v3`; the
  generated `@Controller` ignores the server URL, so the prefix is part of each path):
  - The six GET operations listed in the Overview, with operationIds `getSchemas`, `getSchema`,
    `getSchemaRevisions`, `getSchemaRevision`, `getSchemaRevisionMetadataList`, `getSchemaRevisionMetadata`.
  - Query parameters `page[after]` (integer ≥ 1, default 1) and `page[size]` (integer 1–50, default 10) on the
    list operations.
  - Path parameter patterns: `schemaId` `^z[1-9A-HJ-NP-Za-km-z]+$`, `schemaRevisionId` and `metadataId` `^0x[0-9a-f]{64}$`.
  - Schemas `SchemaList`, `SchemaListItem`, `RevisionList`, `RevisionListItem`, `MetadataList`, `MetadataListItem`,
    `Links` and `ProblemDetails`.
  - Raw schema and metadata bodies are free-form `type: object`.
- `api/schema-management.yaml` (own design, base path `/schema`, analogous to the TIL `/issuer` API):
  - `POST /schema`, body `SchemaRequest {schema: object (required), metadata: object[] (optional)}`.
    Returns 201 with a `Location` header pointing at the TSR URL and a body `SchemaCreated {schemaId, schemaRevisionId, metadataIds[]}`.
    Returns 409 if the schema already exists.
  - `PUT /schema/{schemaId}`, same body. Adds a new revision and returns 200 with `SchemaCreated`.
    Returns 404 for an unknown schema and 409 if an identical revision already exists **in this schema**
    (including a revert A -> B -> A). The same content under a different schema is allowed; see Step 3.
  - `DELETE /schema/{schemaId}` deletes the schema with all revisions and metadata. Returns 204, or 404.
  - `POST /schema/{schemaId}/revisions/{schemaRevisionId}/metadata`, body: free-form object.
    Returns 201 with `{metadataId}`, or 404/409.
  - `DELETE /schema/{schemaId}/revisions/{schemaRevisionId}/metadata/{metadataId}` returns 204 or 404.
  - Errors use `ProblemDetails`.
- Dependencies: `micronaut-validation` (compile) and `micronaut-validation-processor` (annotation processor).
  Without them the generated `jakarta.validation` annotations (`@Pattern`, `@Min`, `@Max`) are not enforced, and
  malformed IDs or paging values would fall through to 404/500 instead of 400.
- Codegen in `pom.xml`: `micronaut-maven-plugin` goal `generate-openapi-server`, one execution per spec, using
  micronaut-openapi-generator 7.x.
  - Packages: `org.fiware.iam.tsr.api`/`.model` and `org.fiware.iam.management.api`/`.model`.
  - Options: serde/`@Serdeable` models, `useBeanValidation=true`, `useOptional=false`, no reactive return types,
    generate interfaces only (no controller stubs).
  - Fallback if the plugin goal can't handle two specs: `openapi-generator-maven-plugin` (`java-micronaut-server`)
    plus `build-helper-maven-plugin`, as TIL does.
  - Bracketed query names (`page[after]`) must keep their wire name through `@QueryValue("page[after]")`. Verify this
    in the generated code.
  - Free-form JSON is `io.micronaut.json.tree.JsonNode`. Map the free-form `type: object` (request `schema`,
    `metadata[]`, the metadata POST body, and the raw-body GET responses) to it with `typeMappings`/`importMappings`
    in both executions. Check in the generated interfaces that these are `JsonNode`/`List<JsonNode>` and not
    `Object`/`Map<String, Object>`. Boxed Maps can change numbers before hashing, and returning a `String` from such
    an operation would be serialised as a JSON string literal (double-encoding one layer above the jsonb issue).
- Test: `OpenApiSpecTest`, a parameterized test over both spec files, checks that each parses without errors using
  `io.swagger.parser.v3:swagger-parser` (test scope).

Acceptance: `mvn verify` generates both interface sets, compiles, and the spec test passes.

### Step 3: Persistence layer (Postgres, Flyway, Micronaut Data JDBC)
- Dependencies: `micronaut-data-jdbc`, `micronaut-data-processor` (annotation processor), `micronaut-jdbc-hikari`,
  `org.postgresql:postgresql`, `micronaut-flyway` + `flyway-database-postgresql`; test: `org.testcontainers:postgresql`,
  `org.testcontainers:junit-jupiter`.
- `src/main/resources/db/migration/V1__init.sql`:
  - `schema(id varchar PRIMARY KEY, created_at timestamptz, updated_at timestamptz)`.
  - `schema_revision(pk bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, id varchar NOT NULL,
    schema_id varchar NOT NULL REFERENCES schema ON DELETE CASCADE, revision_number int NOT NULL, content jsonb NOT NULL,
    created_at timestamptz, UNIQUE(schema_id, id), UNIQUE(schema_id, revision_number))`.
  - `revision_metadata(pk bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, id varchar NOT NULL,
    revision_pk bigint NOT NULL REFERENCES schema_revision(pk) ON DELETE CASCADE, content jsonb NOT NULL,
    created_at timestamptz, UNIQUE(revision_pk, id))`.
  - Revision and metadata IDs are pure content hashes, so they are unique **per schema** (per revision for metadata),
    not globally. The same content may appear under two schemas. The surrogate `pk` keeps the entities simple
    (no `@EmbeddedId`) and is never exposed through the API.
  - Indexes on the FK columns.
- `org.fiware.iam.persistence`:
  - `@MappedEntity` records `SchemaEntity`, `SchemaRevisionEntity` and `RevisionMetadataEntity`, with `content` as
    `String` + `@TypeDef(type = DataType.JSON)` mapped to jsonb.
    Depending on the Micronaut Data version, this mapping can double-encode the String as a JSON string literal or fail
    with `jsonb vs character varying`. If it does, fall back to `@ColumnTransformer(write = "?::jsonb")` on a plain
    `String` column.
  - `@JdbcRepository(dialect = POSTGRES)` interfaces with pageable finders, e.g.
    `Page<SchemaEntity> findAll(Pageable)`, `Page<SchemaRevisionEntity> findBySchemaId(String, Pageable)`,
    `Optional<SchemaRevisionEntity> findFirstBySchemaIdOrderByRevisionNumberDesc(String)`,
    `Optional<SchemaRevisionEntity> findBySchemaIdAndId(String, String)`, and metadata equivalents keyed by `revision_pk`.
  - Every paged finder has a deterministic, unique sort, because without `ORDER BY` Postgres may repeat or skip rows
    across pages: schemas by `(created_at, id)`, revisions by `revision_number`, metadata by `pk`. Pass it as the
    `Sort` of the `Pageable`, or use `OrderBy...` finder names.
  - EBSI's 1-based `page[after]` maps to Micronaut's 0-based `Pageable.from(pageAfter - 1, pageSize, sort)`.
  - `SchemaRepository.findByIdForUpdate(String)` (Micronaut Data `ForUpdate` suffix, i.e. `SELECT ... FOR UPDATE`),
    used by Step 4 to serialise revision numbering.
- `application.yaml`: datasource from env (`DATASOURCES_DEFAULT_URL`, etc.) with defaults for localhost. Keep Hikari
  pool small (`maximum-pool-size` and `minimum-idle` as configurable properties). Enable Flyway.
- `docker-compose.yaml` with Postgres for local runs.
- Tests: an abstract `PostgresTestBase` providing a Testcontainers Postgres through `TestPropertyProvider`, and
  repository ITs for CRUD, cascade delete, paging order, latest-revision lookup, and the same revision content
  stored under two schemas.
  - Paging-order IT: insert more rows than one page, with equal `created_at` values, and assert that walking all
    pages returns every row exactly once in the defined order.
  - jsonb IT: assert `jsonb_typeof(content) = 'object'` with a raw SQL query, because a plain round trip still passes
    when the value is double-encoded.
  - Move `ApplicationTest` from Step 1 onto `PostgresTestBase`. Once the datasource and Flyway exist, the context
    can't start without a database, and the JDBC health indicator would report `/health` as DOWN.

Acceptance: migrations apply on Testcontainers Postgres, and the repository ITs pass.

### Step 4: Domain service and ID derivation
- `org.fiware.iam.service.IdGenerator`:
  - JCS canonicalization (RFC 8785) using `io.github.erdtman:java-json-canonicalization`, or a small
    in-house implementation if the library isn't native-friendly.
  - SHA-256 hashing, plus a small hand-written base58btc encoder. Name the multibase prefix `z` and the hex prefix
    `0x` as constants.
  - Methods `revisionId(json)`, `schemaId(firstRevisionJson)` and `metadataId(json)`.
  - The service serialises each incoming `JsonNode` once with `JsonMapper.writeValueAsString`. That one string is
    hashed (after JCS) and stored in the jsonb column, so IDs and stored content come from the same text. Reads parse
    the stored text back into a `JsonNode`.
  - Number rule (owner decision: behave like EBSI): any number is accepted as long as its nearest IEEE-754 double is
    finite. IDs are computed over the JCS form, where every number is serialised as that double (ECMAScript
    shortest form), while jsonb stores and returns the exact value as sent. Because the stored exact value rounds to
    the same double again, `sha256(JCS(GET body))` still equals the ID.
    - Only numbers that overflow to `±Infinity` (e.g. `1e400`) get a 400 that names the value, because JCS cannot
      serialise them. Check this explicitly before canonicalising, so the canonicalizer never throws.
    - Numbers that Postgres `numeric` cannot store also get a 400 that names the value, because jsonb would fail the
      INSERT with SQLState `22003`. Compare the parsed `BigDecimal` against named constants for numeric's limits:
      at most 16383 digits after the decimal point (`scale()`, trailing zeros count, e.g. `1e-20000`), and at most
      131072 before it (cannot be hit by a finite double, but check it anyway).
      Underflow alone is fine: `1e-400` is stored exactly and canonicalises to `0`.
    - Accepted consequence: two documents that differ only beyond double precision (e.g. `9007199254740993` vs
      `9007199254740992`) get the same ID. Within one schema the second is a duplicate revision (409), like in EBSI.
  - Numbers must reach the service exactly, so stored content keeps the client's value (e.g. int64 max
    `9223372036854775807` must not be stored as `9223372036854775808` or `9.223372036854776E18`). Floats must arrive
    as `BigDecimal` and large integers as `BigInteger`, never as a `Double` rounded during parsing. If serde-jackson's
    `JsonNode` decoding yields a `Double`, register a custom `JsonNode` deserializer that reads numbers with
    jackson-core's `getDecimalValue()`/`getBigIntegerValue()`.
  - Postgres `jsonb` rejects the string escape `\u0000` (in values or keys). The service walks the incoming
    `JsonNode` and rejects it with 400 before any INSERT. The Step 5 handlers back this up for anything missed.
  - The same walk rejects unpaired UTF-16 surrogates (e.g. `"\ud800"`, `"\udc00"`, in values or keys) with 400.
    Otherwise serialisation, JCS or the driver's UTF-8 encoding would throw (500) or replace them with `?`, so stored
    content and ID would no longer match what the client sent. Valid pairs such as `"\ud83d\ude00"` are accepted.
- `org.fiware.iam.service.SchemaService` (`@Singleton`, `@Transactional` on writes):
  - Writes: `create(schema, metadata)`, `addRevision(schemaId, schema, metadata)`, `delete(schemaId)`,
    `addMetadata(schemaId, revisionId, metadata)` and `deleteMetadata(...)`.
  - Read methods return pages and raw JSON.
  - Revision numbers increase per schema, and `updated_at` is maintained. `addRevision`, `addMetadata` and
    `deleteMetadata` first lock the parent row with `SchemaRepository.findByIdForUpdate` inside the `@Transactional`
    write, so concurrent `PUT`s on one schema serialise and each reads the current max revision number.
  - Conflicts are checked explicitly before inserting (existing schemaId, revision ID within the schema, metadata ID
    within the revision) and raise `ConflictException`. As a backstop, a unique-constraint violation from the
    database (e.g. two concurrent `POST /schema` with the same body) is also translated to `ConflictException`,
    so it never surfaces as a 500.
- `org.fiware.iam.exception`: `SchemaNotFoundException`, `RevisionNotFoundException`, `MetadataNotFoundException`,
  `ConflictException`.
- Validation: the schema body must be a non-empty JSON object. Do not validate the JSON-Schema dialect; EBSI accepts any.
- Tests:
  - Parameterized `IdGeneratorTest`: known vectors, key-order independence, and the expected formats.
  - Parameterized number vectors (input -> JCS form, or 400), following the number rule above:
    `9007199254740991` -> `9007199254740991`, `9007199254740992` -> `9007199254740992`,
    `9007199254740993` -> `9007199254740992`, `9223372036854775807` -> `9223372036854776000`,
    `-9223372036854775808` -> `-9223372036854776000`, `1152921504606846976` (2^60) -> `1152921504606847000`,
    `0.1` -> `0.1`, `0.1000000000000000000000001` -> `0.1`, `1e300` -> `1e+300`, `1E-7` -> `1e-7`, `-0` -> `0`,
    `1.50` -> `1.5`, `1e-400` -> `0`; rejected: `1e400`, `-1e400`, `1e-20000`. Also check that the 1e300 that jsonb returns as a 301-digit integer
    canonicalises back to `1e+300`.
  - Validation tests: a `\u0000` escape and the lone surrogates `\ud800` and `\udc00`, each in a string value or a key,
    get a 400. A valid surrogate pair is accepted.
  - Service ITs on `PostgresTestBase`: create, add revision, duplicate revision in the same schema gives a conflict
    (also the revert A -> B -> A), the same content as a revision of schema A and as a new schema B succeeds,
    concurrent `addRevision` calls on one schema yield consecutive revision numbers without errors, delete cascades.
    A schema containing `9223372036854775807` and a 25-digit decimal is read back with both values unchanged.
    Adding a revision that differs from the latest only beyond double precision gives a conflict.

Acceptance: all ID and service tests pass, and IDs match the regex patterns from the specs.

### Step 5: Management API (create/update/delete)
- `org.fiware.iam.management.SchemaManagementController` implements the generated management API interface
  and delegates to `SchemaService`.
- The `Location` header uses a configurable `registry.base-url`, falling back to the request host.
- `org.fiware.iam.exception` holds `ExceptionHandler`s that map domain exceptions and bad requests to
  `application/problem+json`: 400, 404 and 409 with `type: about:blank`, `title`, `status` and `detail`.
  - 400 covers `jakarta.validation.ConstraintViolationException` (replacing Micronaut's default
    `ConstraintExceptionHandler`), conversion errors for non-numeric paging values, and unreadable bodies.
    It also covers the Step 4 number (non-finite, outside numeric's range), `\u0000` and lone-surrogate rejections,
    and, as a backstop, Postgres data exceptions on jsonb input (SQLState `22P05` untranslatable character, `22P02`
    invalid text representation, `22003` numeric value out of range) so they never surface as a 500.
  - 409 covers `ConflictException`.
- Tests: `SchemaManagementControllerIT` with `@MicronautTest` + Postgres and `HttpClient`. Cover the happy paths
  and the 400/404/409 cases, using parameterized tests for the error matrix. The 400 matrix includes `1e400`,
  `-1e400`, `1e-20000`, a `\u0000` escape and a lone `\ud800`, each in both `schema` and `metadata`. `9223372036854775807` and a 25-digit decimal
  are accepted (201).

Acceptance: every management operation behaves as the spec says, and the ITs pass.

### Step 6: EBSI TSR v3 read API with paging
- `org.fiware.iam.tsr.TrustedSchemasRegistryController` implements the generated TSR interface.
- `org.fiware.iam.tsr.PageLinks` is a helper that builds the `self`/`first`/`prev`/`next`/`last` URLs and `total`/`pageSize`.
  It matches EBSI: links always present, `prev`/`next` clamped, and an empty result still links to page 1.
- `href`s are absolute and based on `registry.base-url`, or on the request when that is unset.
- Raw schema and metadata bodies are returned as the `JsonNode` parsed from the stored jsonb, with content type
  `application/json` (never as a `String`, see Step 2).
  The metadata endpoints also accept `Accept: application/ld+json`.
- 400 on invalid IDs or paging values (enforced by the bean-validation annotations from Step 2 and mapped by the
  Step 5 handlers), and 404 when not found, all as problem+json.
- Tests:
  - Parameterized `PageLinksTest` covering first, middle, last and empty pages.
  - `TrustedSchemasRegistryControllerIT`: create data through the management API, then check every read
    endpoint, the response shapes, paging across several pages, and the errors. Parameterized 400 cases: malformed
    `schemaId`/`schemaRevisionId`/`metadataId`, `page[after]=0`, `page[size]=0`, `page[size]=51`, non-numeric paging.
  - Round-trip check: every raw `GET` returns a JSON object (not a string), and `sha256(JCS(body))` equals the ID in
    the URL (`schemaRevisionId` or `metadataId`; for the first revision it also derives the `schemaId`). Use a fixture
    with nested objects, integers inside and beyond double precision (`9007199254740991`, `9007199254740993`,
    `9223372036854775807`, `-9223372036854775808`, `1e300`) and decimals (`0.1`, `123.456`, `1E-7`, a 25-digit
    decimal). Also assert that the integers beyond double precision come back exactly as sent. Double-encoding,
    number drift in storage and a hash over the wrong number form then all fail the test.

Acceptance: response shapes match the Overview examples, and all tests pass.

### Step 7: Native image, minimal footprint, and documentation
- `pom.xml`:
  - Native build via `mvn package -Dpackaging=docker-native`, with the builder image GraalVM CE for JDK 25.
  - Base image `gcr.io/distroless/cc-debian12` (or a mostly-static build).
  - Image name `quay.io/fiware/schema-registry` by default, overridable through properties.
  - `micronaut-maven-plugin` `nativeImageBuildArgs`: `--gc=serial`, `-O2`, `-march=compatibility`,
    `-R:MaxHeapSize=<configurable, e.g. 64m>`, `--no-fallback`.
  - Add a `native-image.properties` or reflection/resource config under `src/main/resources/META-INF/native-image/...`
    only where the build needs one (Flyway migrations, JSON canonicalizer).
- Runtime footprint tuning in `application.yaml`:
  - Netty event-loop threads, IO executor and Hikari pool made small and configurable.
  - Nothing eager-initialized that isn't needed.
- `.github/workflows/native.yaml`:
  1. Build the native image.
  2. Start it against a Postgres service container.
  3. Smoke-test `GET /health` and a create/read round trip with `curl`.
  4. Report the RSS from `docker stats --no-stream`.
- `README.md` covers:
  - Purpose, with links to EBSI TSR v3 and TIL.
  - API overview, with links to `api/*.yaml`.
  - ID derivation: IDs are hashed over the JCS form, so numbers count as their nearest double (as in EBSI), while
    the stored and returned JSON keeps the exact numbers. Documents differing only beyond double precision share an ID.
  - Configuration table (datasource, `registry.base-url`, pool and thread settings).
  - Running with docker-compose.
  - Building JVM and native images.
  - Measured memory footprint.
- Add the app service to `docker-compose.yaml`.

Acceptance:
- The native image builds and passes the smoke test against Postgres.
- Idle RSS is measured and documented, with a target of well under 100 MB.
- The README is complete.
