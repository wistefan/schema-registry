# schema-registry

## Overview
Implementation of the EBSI Trusted Schemas Registry (TSR) **v3 read API** plus a separate management
API (create/update/delete) backed by PostgreSQL. Modelled after
[FIWARE/trusted-issuers-list](https://github.com/FIWARE/trusted-issuers-list) and shipped as a GraalVM native image.
Work follows `IMPLEMENTATION_PLAN.md`. The repo is greenfield, so paths below are the agreed layout.

## Tech Stack
- Language: Java 25 (records, no Lombok)
- Build: Maven, parent `io.micronaut.platform:micronaut-parent` 5.2.x, `micronaut-maven-plugin`
- Framework: Micronaut 5 (netty server, `micronaut-serde-jackson` and **not** jackson-databind, Micronaut Data JDBC, Flyway)
- API codegen: OpenAPI 3 specs in `api/`, generated with micronaut-openapi-generator (`generate-openapi-server` goal)
- DB: PostgreSQL only (JSONB columns)
- Test: JUnit 5, `micronaut-test-junit5`, Testcontainers (Postgres), parameterized tests
- Runtime: GraalVM native image (`-Dpackaging=docker-native`), minimal (distroless) base image

## Project Structure
```
api/trusted-schemas-registry.yaml   EBSI TSR v3 read API (GET only)
api/schema-management.yaml          own management API (POST/PUT/DELETE)
src/main/java/org/fiware/iam/
  Application.java
  tsr/          read API controller, paging/link helpers
  management/   management API controller
  service/      SchemaService, IdGenerator (JCS + sha256 + multibase)
  persistence/  @MappedEntity records + JDBC repositories
  exception/    exceptions + problem+json handlers
src/main/resources/application.yaml
src/main/resources/db/migration/    Flyway V<n>__*.sql
src/test/java/...                   unit + Testcontainers ITs
.github/workflows/                  CI (test, native build)
```
Generated code: `target/generated-sources/openapi` (packages `org.fiware.iam.tsr.api|model`,
`org.fiware.iam.management.api|model`). Never edit generated code. Change the spec instead.

## Build & Test
```
mvn clean verify                              # compile, codegen, unit + integration tests (needs Docker)
mvn package -Dpackaging=docker-native         # native image as a Docker image
mvn mn:run                                    # run locally (needs Postgres, see README)
```
- JDK 25 is required. Install Temurin 25 or GraalVM 25 if `java -version` shows an older JDK.
- Docker socket: `/shared/docker.sock`. Testcontainers needs `DOCKER_HOST=unix:///shared/docker.sock`.
  If you get "permission denied", run `sudo chmod 666 /shared/docker.sock`.

## Key Conventions
- Contract first: change `api/*.yaml` and then regenerate. Controllers implement the generated interfaces.
- EBSI compatibility: paths under `/trusted-schemas-registry/v3`, paging via `page[after]` (1-based page number)
  and `page[size]` (default 10, max 50), list response `{self, items, total, pageSize, links{first,prev,next,last}}`.
  Errors are RFC 7807 `application/problem+json` (`type`, `title`, `status`, `detail`).
- IDs: `schemaRevisionId = "0x" + hex(sha256(JCS(schema)))`; `schemaId = "z" + base58btc(sha256(JCS(first revision)))`;
  `metadataId = "0x" + hex(sha256(JCS(metadata)))`.
- Native-image friendly: no runtime reflection, no Hibernate/JPA, `@Serdeable`/`@Introspected` types, small dependency set.
- No magic numbers. Use named constants or config properties.
- Doc comments: one short Javadoc line per public class or method; add a second line only for non-obvious contracts.
  No `@param`/`@return` echoes. Inline comments explain *why* only.

## Important Files
- `pom.xml` sets the versions, the codegen executions and the native config
- `api/*.yaml` are the API contracts
- `src/main/resources/application.yaml` holds the datasource, Flyway and server tuning settings
- `IMPLEMENTATION_PLAN.md` lists the step-by-step plan
