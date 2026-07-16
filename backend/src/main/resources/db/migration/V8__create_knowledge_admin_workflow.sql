CREATE TABLE knowledge_documents (
    id UUID PRIMARY KEY,
    original_filename VARCHAR(255) NOT NULL,
    sha256 VARCHAR(64) NOT NULL,
    version INTEGER NOT NULL DEFAULT 1,
    status VARCHAR(20) NOT NULL,
    created_by BIGINT NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    page_count INTEGER,
    ocr_page_count INTEGER,
    ocr_used BOOLEAN NOT NULL DEFAULT FALSE,
    chunk_count INTEGER,
    error_code VARCHAR(100),
    error_message VARCHAR(1000),
    active BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE INDEX idx_knowledge_status_active ON knowledge_documents(status, active);
CREATE UNIQUE INDEX idx_knowledge_sha256 ON knowledge_documents(sha256);

CREATE TABLE knowledge_audit_events (
    id BIGSERIAL PRIMARY KEY,
    actor_id BIGINT NOT NULL REFERENCES users(id),
    action VARCHAR(50) NOT NULL,
    resource_id UUID NOT NULL,
    result VARCHAR(20) NOT NULL,
    metadata JSONB,
    created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_knowledge_audit_resource ON knowledge_audit_events(resource_id);
