ALTER TABLE users
    ADD COLUMN kitchen_name varchar(150),
    ADD COLUMN kitchen_address varchar(500),
    ADD COLUMN kitchen_lat double precision CHECK (kitchen_lat BETWEEN -90 AND 90),
    ADD COLUMN kitchen_lng double precision CHECK (kitchen_lng BETWEEN -180 AND 180);

CREATE INDEX customer_orders_reserved_idx ON customer_orders(listing_id) WHERE status = 'RESERVED';
