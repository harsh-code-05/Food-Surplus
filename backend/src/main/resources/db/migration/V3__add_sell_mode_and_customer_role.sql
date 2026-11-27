ALTER TABLE users
    DROP CONSTRAINT users_role_check,
    ADD CONSTRAINT users_role_check CHECK (role IN ('PROVIDER', 'NGO', 'ADMIN', 'CUSTOMER'));

ALTER TABLE listings
    DROP CONSTRAINT listings_mode_check,
    ADD CONSTRAINT listings_mode_check CHECK (mode IN ('DONATE', 'SELL'));

ALTER TABLE listings
    ADD COLUMN discounted_price_inr integer,
    ADD COLUMN remaining_servings integer,
    ADD COLUMN sell_until timestamptz;

ALTER TABLE listings
    ADD CONSTRAINT listings_sell_fields_check CHECK (
        (mode = 'DONATE'
            AND discounted_price_inr IS NULL
            AND remaining_servings IS NULL
            AND sell_until IS NULL)
        OR
        (mode = 'SELL'
            AND discounted_price_inr IS NOT NULL AND discounted_price_inr > 0
            AND remaining_servings IS NOT NULL AND remaining_servings >= 0 AND remaining_servings <= servings
            AND sell_until IS NOT NULL AND isfinite(sell_until)
            AND pickup_start_at < sell_until AND sell_until <= pickup_end_at)
    );

CREATE INDEX listings_open_sell_idx
    ON listings (sell_until, pickup_end_at)
    WHERE mode = 'SELL' AND status = 'OPEN';
