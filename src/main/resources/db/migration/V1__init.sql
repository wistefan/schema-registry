-- Revision and metadata IDs are content hashes, so they are only unique within their parent.
-- The surrogate pk columns are internal and never exposed through the API.

CREATE TABLE schema (
    id         varchar     PRIMARY KEY,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL
);

CREATE TABLE schema_revision (
    pk              bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    id              varchar     NOT NULL,
    schema_id       varchar     NOT NULL REFERENCES schema (id) ON DELETE CASCADE,
    revision_number int         NOT NULL,
    content         jsonb       NOT NULL,
    created_at      timestamptz NOT NULL,
    UNIQUE (schema_id, id),
    UNIQUE (schema_id, revision_number)
);

CREATE TABLE revision_metadata (
    pk          bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    id          varchar     NOT NULL,
    revision_pk bigint      NOT NULL REFERENCES schema_revision (pk) ON DELETE CASCADE,
    content     jsonb       NOT NULL,
    created_at  timestamptz NOT NULL,
    UNIQUE (revision_pk, id)
);

-- The FK columns schema_id and revision_pk lead the UNIQUE indexes above, so they need no extra index.
CREATE INDEX schema_created_at_id_idx ON schema (created_at, id);
