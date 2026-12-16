ALTER TABLE listings
    ADD COLUMN original_price_inr integer,
    ADD COLUMN prepared_at timestamptz,
    ADD COLUMN auto_donate boolean NOT NULL DEFAULT true,
    ADD COLUMN photo_data text,
    ADD CONSTRAINT listings_original_price_check CHECK (
        original_price_inr IS NULL OR (mode = 'SELL' AND original_price_inr > discounted_price_inr)),
    ADD CONSTRAINT listings_prepared_check CHECK (prepared_at <= pickup_start_at),
    ADD CONSTRAINT listings_photo_limit CHECK (length(photo_data) <= 100000);
