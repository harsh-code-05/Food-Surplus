ALTER TABLE donation_offers
    ADD COLUMN pickup_code varchar(12),
    ADD COLUMN collected_at timestamptz;

ALTER TABLE donation_offers
    DROP CONSTRAINT donation_offers_status_check,
    ADD CONSTRAINT donation_offers_status_check
        CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'EXPIRED', 'COLLECTED'));

ALTER TABLE donation_offers
    ADD CONSTRAINT donation_offers_collection_check CHECK (
        (status = 'COLLECTED' AND collected_at IS NOT NULL AND isfinite(collected_at) AND pickup_code IS NOT NULL)
        OR (status <> 'COLLECTED' AND collected_at IS NULL)
    );

CREATE INDEX donation_offers_listing_status_idx
    ON donation_offers (listing_id, status);
