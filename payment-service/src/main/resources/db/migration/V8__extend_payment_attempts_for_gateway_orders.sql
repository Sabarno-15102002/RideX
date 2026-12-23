-- Store the provider order separately from the provider payment.
ALTER TABLE payment_attempts
    ADD COLUMN provider_order_id VARCHAR(255);

-- Store an immutable snapshot of the amount and currency
-- associated with each individual payment attempt.
ALTER TABLE payment_attempts
    ADD COLUMN amount NUMERIC(12, 2),
    ADD COLUMN currency VARCHAR(3),
    ADD COLUMN payment_method VARCHAR(30);

-- Backfill historical attempts from their parent payments.
UPDATE payment_attempts pa
SET
    amount = p.amount,
    currency = p.currency,
    payment_method = p.payment_method
FROM payments p
WHERE p.id = pa.payment_id;

-- Fail migration rather than silently creating incomplete attempts.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM payment_attempts
        WHERE amount IS NULL OR currency IS NULL
    ) THEN
        RAISE EXCEPTION
            'Unable to backfill payment attempt amount/currency';
    END IF;
END $$;

ALTER TABLE payment_attempts
    ALTER COLUMN amount SET NOT NULL,
    ALTER COLUMN currency SET NOT NULL;

-- One provider order must belong to only one attempt.
CREATE UNIQUE INDEX uk_payment_attempts_provider_order_id
    ON payment_attempts(provider_order_id)
    WHERE provider_order_id IS NOT NULL;

-- Useful for finding attempts requiring recovery/reconciliation.
CREATE INDEX idx_payment_attempts_status_created_at
    ON payment_attempts(status, created_at);
