# schema-registry

An implementation of the read API of the [EBSI Trusted Schemas Registry (TSR) v3](https://hub.ebsi.eu/apis/pilot/trusted-schemas-registry/v3)
with its own management API for creating, updating and deleting schemas. Data is stored in PostgreSQL.
It follows the approach of [FIWARE Trusted Issuers List](https://github.com/FIWARE/trusted-issuers-list): the API
contracts come first, as OpenAPI specs, and the server interfaces are generated from them. The service is built with
Micronaut 5 on Java 25 and ships as a small GraalVM native image.

## API

| API | Spec | Base path |
|-----|------|-----------|
| Trusted Schemas Registry v3 (read only, EBSI compatible) | [api/trusted-schemas-registry.yaml](api/trusted-schemas-registry.yaml) | `/trusted-schemas-registry/v3` |
| Schema management (create/update/delete, no auth) | [api/schema-management.yaml](api/schema-management.yaml) | `/schema` |
| Health | – | `/health` |

TSR v3 endpoints:

| Method and path | Returns |
|-----------------|---------|
| `GET /schemas` | Paged list of `{schemaId, href}` |
| `GET /schemas/{schemaId}` | Raw JSON schema of the latest revision |
| `GET /schemas/{schemaId}/revisions` | Paged list of `{schemaRevisionId, href}`, oldest first |
| `GET /schemas/{schemaId}/revisions/{schemaRevisionId}` | Raw JSON schema of that revision |
| `GET /schemas/{schemaId}/revisions/{schemaRevisionId}/metadata` | Paged list of `{metadataId, href}` |
| `GET /schemas/{schemaId}/revisions/{schemaRevisionId}/metadata/{metadataId}` | Raw metadata document (`application/json` or `application/ld+json`) |

Lists are paged as in EBSI. `page[after]` is the 1-based page number (default 1) and `page[size]` the page size
(default 10, max 50). Responses have the form `{self, items, total, pageSize, links{first, prev, next, last}}`.
All `href`s are absolute URLs. Errors are RFC 7807 `application/problem+json` documents (`type`, `title`, `status`,
`detail`). The blockchain-only endpoints of EBSI (contract details, ABI) are out of scope.

Management endpoints:

| Method and path | Effect |
|-----------------|--------|
| `POST /schema` | Creates a schema from `{schema, metadata?[]}`. Returns `201` with `{schemaId, schemaRevisionId, metadataIds}` and the TSR URL in `Location` |
| `PUT /schema/{schemaId}` | Adds a new revision (same body). Returns `409` if a revision with the same content exists |
| `DELETE /schema/{schemaId}` | Deletes the schema with all revisions and metadata |
| `POST /schema/{schemaId}/revisions/{schemaRevisionId}/metadata` | Attaches a metadata document to a revision |
| `DELETE /schema/{schemaId}/revisions/{schemaRevisionId}/metadata/{metadataId}` | Removes a metadata document |

Example:

```shell
curl -i -X POST localhost:8080/schema -H 'Content-Type: application/json' \
  -d '{"schema": {"$schema": "https://json-schema.org/draft/2020-12/schema", "type": "object"}}'
curl localhost:8080/trusted-schemas-registry/v3/schemas
```

## ID derivation

All IDs are content hashes over the [RFC 8785 (JCS)](https://www.rfc-editor.org/rfc/rfc8785) canonical form of the
document:

| ID | Derivation |
|----|------------|
| `schemaRevisionId` | `"0x"` + hex(sha256(JCS(schema))) |
| `schemaId` | `"z"` + base58btc(sha256(JCS(first revision))) |
| `metadataId` | `"0x"` + hex(sha256(JCS(metadata))) |

JCS serialises numbers as their nearest IEEE 754 double, as EBSI does. The registry stores and returns each document
exactly as it was sent, numbers included, but documents that only differ beyond double precision (for example
`9007199254740993` and `9007199254740992`) get the same ID and count as the same content.

## Configuration

`src/main/resources/application.yaml` holds the defaults. Every property can be overridden through an environment
variable: upper-case it and replace `.` and `-` with `_`, e.g. `datasources.default.url` → `DATASOURCES_DEFAULT_URL`.

| Property | Default | Description |
|----------|---------|-------------|
| `datasources.default.url` | `jdbc:postgresql://localhost:5432/schemaregistry` | JDBC URL of the PostgreSQL database |
| `datasources.default.username` | `schemaregistry` | Database user |
| `datasources.default.password` | `schemaregistry` | Database password |
| `datasources.default.maximum-pool-size` | `5` | Maximum number of database connections, which also caps concurrent DB work |
| `datasources.default.minimum-idle` | `1` | Idle connections kept open |
| `registry.base-url` | unset | Origin of `Location` headers and TSR links, e.g. `https://tsr.example.org`. If unset, the request's host is used, honouring forwarded headers |
| `micronaut.server.port` | `8080` | HTTP port |
| `micronaut.netty.event-loops.default.num-threads` | `2` | Netty event-loop threads, which handle all HTTP I/O |
| `micronaut.server.netty.parent.threads` | `1` | Netty acceptor threads |
| `micronaut.executors.io.type` / `n-threads` | `fixed` / `4` | Size of Micronaut's I/O executor |

The database schema is created and migrated by Flyway at startup. Request handlers run on virtual threads, so the
number of requests served in parallel is limited by the connection pool rather than by a thread pool.

The native image caps its heap at 64 MB by default (`-R:MaxHeapSize`, set at build time through the
`native.max-heap-size` Maven property). Pass `-Xmx<size>` to the binary to override it at runtime.

## Running

With docker-compose, after building an image (see below):

```shell
docker compose up
```

This starts PostgreSQL and the registry on <http://localhost:8080>. `docker compose up postgres` starts only the
database, which is what `mvn mn:run` needs to run the service locally.

## Building

JDK 25 is required. The integration tests use Testcontainers and need Docker.

```shell
mvn clean verify                          # build and run unit and integration tests
mvn package                               # runnable JVM jar: java -jar target/schema-registry-*.jar
mvn package -Dpackaging=docker            # JVM image
mvn package -Dpackaging=docker-native     # native image, built inside a GraalVM CE 25 builder container
mvn package -Dpackaging=native-image      # native binary for the host, needs a local GraalVM 25
```

Both images are tagged `quay.io/fiware/schema-registry:<project version>`. Override the tag with
`-Dimage.repository=...` and `-Dimage.tag=...`.

The native image is a mostly-static binary (only glibc is linked dynamically) on `gcr.io/distroless/cc-debian12:nonroot`.
It is built with the serial GC, `-O2` and `-march=compatibility`, so it runs on any x86-64 CPU.
`scripts/smoke-test.sh [base-url]` runs a create/read/delete round trip against a running instance. CI runs it
against the native image (`.github/workflows/native.yaml`).

## Memory footprint

Measured with the native image (`mvn package -Dpackaging=docker-native`, 175 MB image) against PostgreSQL 17 on
an x86-64 host with 32 CPUs. Startup, including the Flyway migration check, takes under 100 ms.

| Situation | `docker stats` | Anonymous RSS | Threads |
|-----------|----------------|---------------|---------|
| Idle, `--cpus 2` | 23 MiB | 22 MiB | 8 |
| Idle, no CPU limit | 30 MiB | 27 MiB | 45 |
| After 500 creates and 250 list requests, 16 clients in parallel | 32 MiB | 27 MiB | 58 |

`docker stats` reports the container's working set, which is what memory limits apply to. The process's `VmRSS` is
about 75 MB higher, because it also counts the pages of the native binary mapped from disk. Those pages are clean,
and the kernel can drop them and read them back when it needs memory. Netty and the connection pool are sized in
`application.yaml`. The virtual-thread scheduler and the common fork-join pool follow the number of CPUs the
container sees, so set a CPU limit (as with `--cpus 2` above) to keep the thread count low.

## License

Apache 2.0, see [LICENSE](LICENSE).
