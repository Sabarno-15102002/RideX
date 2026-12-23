CREATE TABLE unmatched_provider_webhooks (
    id UUID PRIMARY KEY,

    provider VARCHAR(50) NOT NULL,
    event_id VARCHAR(255) NOT NULL,
    event_type VARCHAR(100) NOT NULL,

    provider_payment_id VARCHAR(255),
    provider_refund_id VARCHAR(255),
    refund_status VARCHAR(30) NOT NULL,
    amount_paise BIGINT NOT NULL,
    currency VARCHAR(3) NOT NULL,
    failure_reason VARCHAR(1000),

    raw_payload TEXT NOT NULL,

    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    retry_count INTEGER NOT NULL DEFAULT 0,
    max_retries INTEGER NOT NULL DEFAULT 10,

    first_received_at TIMESTAMP WITH TIME ZONE NOT NULL,
    last_attempt_at TIMESTAMP WITH TIME ZONE,
    next_attempt_at TIMESTAMP WITH TIME ZONE,
    resolved_at TIMESTAMP WITH TIME ZONE,

    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,

    CONSTRAINT uk_unmatched_provider_event
        UNIQUE (provider, event_id),

    CONSTRAINT chk_unmatched_retry_count
        CHECK (retry_count >= 0),

    CONSTRAINT chk_unmatched_max_retries
        CHECK (max_retries > 0),

    CONSTRAINT chk_unmatched_amount
        CHECK (amount_paise > 0)
);

CREATE INDEX idx_unmatched_webhooks_retry
    ON unmatched_provider_webhooks(status, next_attempt_at);

CREATE INDEX idx_unmatched_webhooks_payment
    ON unmatched_provider_webhooks(provider_payment_id);

CREATE INDEX idx_unmatched_webhooks_refund
    ON unmatched_provider_webhooks(provider_refund_id);