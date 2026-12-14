# schema-registry

An implementation of the read API of the [EBSI Trusted Schemas Registry (TSR) v3](https://hub.ebsi.eu/apis/pilot/trusted-schemas-registry/v3)
with its own management API for creating, updating and deleting schemas. Data is stored in PostgreSQL.
It follows the approach of [FIWARE Trusted Issuers List](https://github.com/FIWARE/trusted-issuers-list): the API
contracts come first, as OpenAPI specs, and the server interfaces are generated from them. The service is built with
Micronaut 5 on Java 25 and ships as a small GraalVM native image.

## API

| API | Spec | Base path | Port |
|-----|------|-----------|------|
| Trusted Schemas Registry v3 (read only, EBSI compatible) | [api/trusted-schemas-registry.yaml](api/trusted-schemas-registry.yaml) | `/trusted-schemas-registry/v3` | `8080` |
| Schema management (create/update/delete, no auth, see [Securing the management API](#securing-the-management-api)) | [api/schema-management.yaml](api/schema-management.yaml) | `/schema` | `8081` |
| Health | – | `/health` | `8080` |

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
| `POST /schema` | Creates a schema from `{schema, metadata?[]}`. Returns `201` with `{schemaId, schemaRevisionId, metadataIds}` and the TSR URL in `Location`. The schema ID is derived from the content, so posting the same schema again returns `409`. Use `PUT /schema/{schemaId}` to add a revision instead |
| `PUT /schema/{schemaId}` | Adds a new revision (same body as `POST /schema`; `metadata` is attached to the new revision). Returns `200` with `{schemaId, schemaRevisionId, metadataIds}`, `404` if the schema does not exist, or `409` if this schema already has a revision with the same content (reverting to an earlier revision is not possible) |
| `DELETE /schema/{schemaId}` | Deletes the schema with all revisions and metadata. Returns `204`, or `404` if it does not exist |
| `POST /schema/{schemaId}/revisions/{schemaRevisionId}/metadata` | Attaches the request body (the metadata document itself) to the revision. Returns `201` with `{metadataId}`, `404` if the schema or revision does not exist, or `409` if the revision already has it |
| `DELETE /schema/{schemaId}/revisions/{schemaRevisionId}/metadata/{metadataId}` | Removes a metadata document. Returns `204`, or `404` if it does not exist |

Malformed IDs and documents that break the [content rules](#content-rules) are rejected with `400`.

Example:

```shell
curl -i -X POST localhost:8081/schema -H 'Content-Type: application/json' \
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

JCS serialises numbers as their nearest IEEE 754 double, as EBSI does. The registry stores documents as PostgreSQL
`jsonb`, so a returned document is semantically equal to the one sent but not byte-identical: keys may be reordered,
whitespace is removed, duplicate keys keep only their last value, and numbers are written in plain notation (`1E-7`
is returned as `0.0000001`). Number values are kept exactly, beyond double precision too. To check an ID, hash the
JCS form of the returned document, not its raw bytes. Documents that differ only beyond double precision (for example
`9007199254740993` and `9007199254740992`) get the same ID and count as the same content.

## Content rules

The management API accepts any JSON object. The `schema` must be a non-empty object; metadata may be empty.
Requests are rejected with `400` if a document contains:

- a `\u0000` escape or an unpaired UTF-16 surrogate (in a key or a value);
- a number whose nearest double is infinite (e.g. `1e400`);
- a number PostgreSQL `numeric` cannot hold (more than 16383 digits after the decimal point, e.g. `1e-20000`);
- a number with more than 1000 digits when written out in plain notation (e.g. `1E-1000`), because the document
  could not be read back;
- the same metadata document twice in one request, or more than 100 metadata documents in one request.

The `detail` of the error names the document and the JSON pointer of the offending value.
Request bodies larger than `micronaut.server.max-request-size` (default `1MB`) are rejected with `413`.

## Configuration

`src/main/resources/application.yaml` holds the defaults. Every property can be overridden through an environment
variable: upper-case it and replace `.` and `-` with `_`, e.g. `datasources.default.url` → `DATASOURCES_DEFAULT_URL`.

| Property | Default | Description |
|----------|---------|-------------|
| `datasources.default.url` | `jdbc:postgresql://localhost:5432/schemaregistry` | JDBC URL of the PostgreSQL database |
| `datasources.default.username` | `schemaregistry` | Database user |
| `datasources.default.password` | `schemaregistry` | Database password. Override it outside local development |
| `datasources.default.maximum-pool-size` | `5` | Maximum number of database connections, which also caps concurrent DB work |
| `datasources.default.minimum-idle` | `1` | Idle connections kept open |
| `registry.base-url` | unset | Origin of `Location` headers and TSR links, e.g. `https://tsr.example.org`. If unset, the request's host is used, honouring forwarded headers (a request to the management port gets links on the TSR port), and a warning is logged at startup. Set it in production |
| `micronaut.server.max-request-size` | `1MB` | Largest accepted request body on both ports. Keep it well below the heap size |
| `micronaut.server.port` | `8080` | Port of the TSR read API and `/health` |
| `registry.management.port` | `8081` | Port of the management API (`/schema`); it is not served on `micronaut.server.port` |
| `micronaut.netty.event-loops.default.num-threads` | `2` | Netty event-loop threads, which handle all HTTP I/O |
| `micronaut.server.netty.parent.threads` | `1` | Netty acceptor threads |
| `micronaut.executors.io.type` / `n-threads` | `fixed` / `4` | Size of Micronaut's I/O executor |

The database and its user must exist before the first start. The user needs permission to create tables in the
database. Flyway then creates and migrates the tables at startup, so no manual SQL is needed. Request handlers run on virtual threads, so the
number of requests served in parallel is limited by the connection pool rather than by a thread pool.

The native image caps its heap at 64 MB by default (`-R:MaxHeapSize`, set at build time through the
`native.max-heap-size` Maven property). Pass `-Xmx<size>` as a container argument to override it at runtime, e.g.
`docker run quay.io/seamware/schema-registry:<tag> -Xmx128m`, or `command: ["-Xmx128m"]` in docker-compose. When the
heap is exhausted, requests fail with HTTP 500.

## Securing the management API

The management API (`/schema`) has no authentication. It is served only on its own port, `registry.management.port`
(default `8081`), and not on the public TSR port. Anyone who can reach the management port can add revisions to any
schema (which changes what `GET /schemas/{schemaId}` returns) or delete a schema with its whole history. Do not
expose the management port to untrusted networks: publish only the TSR port through your ingress, and restrict the
management port, for example with a Kubernetes NetworkPolicy or firewall rule, to trusted clients.

Also set `registry.base-url` in production. Without it, `Location` headers and list links are built from the
client-supplied `Host` and `Forwarded`/`X-Forwarded-*` headers, so a shared cache in front of the registry could
serve links to an origin chosen by another client. If you cannot set it, restrict the accepted hosts with
`micronaut.server.host-resolution.allowed-hosts`.

Every successful change through the management API is logged at `INFO` with the affected IDs and the client address.

## Running

With docker-compose, after building an image tagged `local` (see [Building](#building)):

```shell
mvn package -Dpackaging=docker-native -Dimage.tag=local
docker compose up
```

This starts PostgreSQL and the registry, with the TSR API on <http://localhost:8080> and the management API on
<http://localhost:8081>. All ports are bound to `127.0.0.1` only.
`docker compose up postgres` starts only the database, which is what `mvn mn:run` needs to run the service locally.
Compose runs `quay.io/seamware/schema-registry:local` by default. To run another image, set it explicitly, e.g.
`SCHEMA_REGISTRY_IMAGE=quay.io/seamware/schema-registry:ci docker compose up`.

## Building

JDK 25 is required. The integration tests use Testcontainers and need Docker.

```shell
mvn clean verify                          # build and run unit and integration tests
mvn package                               # runnable JVM jar: java -jar target/schema-registry-*.jar
mvn package -Dpackaging=docker            # JVM image
mvn package -Dpackaging=docker-native     # native image, built inside a GraalVM CE 25 builder container
mvn package -Dpackaging=native-image      # native binary for the host, needs a local GraalVM 25
```

Both images are tagged `quay.io/seamware/schema-registry:<project version>`. Override the tag with
`-Dimage.repository=...` and `-Dimage.tag=...`.

The native image is a mostly-static binary (only glibc is linked dynamically) on `gcr.io/distroless/cc-debian12:nonroot`.
It is built with the serial GC, `-O2` and `-march=compatibility`, so it runs on any x86-64 CPU.
`scripts/smoke-test.sh [base-url] [management-url]` (defaults `http://localhost:8080` and `http://localhost:8081`; needs `curl` and `jq`) waits up to
`HEALTH_TIMEOUT_SECONDS` (default 60) for `/health`, then creates a schema, reads it back through every TSR endpoint
and deletes it. Do not run it against a registry whose management API you do not own. CI runs it against the native
image (`.github/workflows/native.yaml`).

## Releases

As in the [Trusted Issuers List](https://github.com/FIWARE/trusted-issuers-list), every pull request needs exactly one
of the labels `major`, `minor` or `patch`. The next version is derived from it with the
[FIWARE semver workflow](https://github.com/FIWARE/github-workflows):

- On every push to a pull request, `.github/workflows/pre-release.yaml` pushes the native image
  `quay.io/seamware/schema-registry:X.Y.Z-PRE-<pull request number>` and publishes a GitHub pre-release of that name.
- On every merge to `main`, `.github/workflows/release.yaml` pushes `quay.io/seamware/schema-registry:X.Y.Z` and
  publishes the GitHub release `X.Y.Z`.

Both need the repository secrets `QUAY_USERNAME` and `QUAY_PASSWORD`. The repository variables `REGISTRY` (default
`quay.io`) and `REPOSITORY` (default `seamware`) change where the image is pushed.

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
