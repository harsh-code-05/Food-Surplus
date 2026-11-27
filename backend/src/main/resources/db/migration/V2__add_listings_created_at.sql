ALTER TABLE listings
    ADD COLUMN created_at timestamptz NOT NULL DEFAULT now();

ALTER TABLE listings
    ADD CONSTRAINT listings_created_at_check CHECK (isfinite(created_at));

CREATE INDEX listings_provider_created_idx
    ON listings (provider_id, created_at DESC, id DESC);
