CREATE TABLE payment_refunds (
    id UUID PRIMARY KEY,

    payment_id UUID NOT NULL UNIQUE
        REFERENCES payments(id),

    provider_payment_id VARCHAR(255) NOT NULL,

    provider_refund_id VARCHAR(255),

    receipt VARCHAR(40) NOT NULL UNIQUE,

    amount NUMERIC(12, 2) NOT NULL,

    currency VARCHAR(3) NOT NULL,

    status VARCHAR(30) NOT NULL,

    failure_reason VARCHAR(500),

    created_at TIMESTAMP WITH TIME ZONE NOT NULL,

    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE UNIQUE INDEX uk_payment_refunds_provider_refund_id
    ON payment_refunds(provider_refund_id)
    WHERE provider_refund_id IS NOT NULL;

CREATE INDEX idx_payment_refunds_status_created_at
    ON payment_refunds(status, created_at);