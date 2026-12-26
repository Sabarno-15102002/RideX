ALTER TABLE trips
    ADD COLUMN cancellation_reason VARCHAR(40),
    ADD COLUMN cancellation_description VARCHAR(500);