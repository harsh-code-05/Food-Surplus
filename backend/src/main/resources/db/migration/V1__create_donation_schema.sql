CREATE TABLE users (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email text NOT NULL,
    password_hash text NOT NULL,
    display_name text NOT NULL,
    phone text,
    role text NOT NULL CONSTRAINT users_role_check CHECK (role IN ('PROVIDER', 'NGO', 'ADMIN')),
    -- Role-specific foreign keys verify account type alongside account identity.
    CONSTRAINT users_id_role_unique UNIQUE (id, role)
);

CREATE UNIQUE INDEX users_email_unique ON users (lower(email));

CREATE TABLE ngo_profiles (
    user_id bigint PRIMARY KEY,
    account_role text GENERATED ALWAYS AS ('NGO'::text) STORED,
    registration_number text NOT NULL CONSTRAINT ngo_profiles_registration_unique UNIQUE,
    contact_name text NOT NULL,
    contact_email text NOT NULL,
    contact_phone text NOT NULL,
    address text NOT NULL,
    latitude double precision NOT NULL,
    longitude double precision NOT NULL,
    member_count integer NOT NULL CONSTRAINT ngo_profiles_member_count_check CHECK (member_count > 0),
    max_servings_per_donation integer NOT NULL,
    accepted_food_type text NOT NULL,
    daily_pickup_start time without time zone NOT NULL,
    daily_pickup_end time without time zone NOT NULL,
    verification_status text NOT NULL DEFAULT 'PENDING',
    reviewed_by bigint,
    reviewer_role text GENERATED ALWAYS AS ('ADMIN'::text) STORED,
    reviewed_at timestamptz,

    CONSTRAINT ngo_profiles_account_fk FOREIGN KEY (user_id, account_role) REFERENCES users (id, role),
    CONSTRAINT ngo_profiles_reviewer_fk FOREIGN KEY (reviewed_by, reviewer_role) REFERENCES users (id, role),
    CONSTRAINT ngo_profiles_coordinates_check CHECK (latitude BETWEEN -90 AND 90 AND longitude BETWEEN -180 AND 180),
    CONSTRAINT ngo_profiles_capacity_check CHECK (max_servings_per_donation > 0),
    CONSTRAINT ngo_profiles_pickup_window_check CHECK (daily_pickup_start < daily_pickup_end),
    CONSTRAINT ngo_profiles_review_check CHECK (
        (verification_status = 'PENDING' AND reviewed_by IS NULL AND reviewed_at IS NULL)
        OR (verification_status IN ('APPROVED', 'REJECTED') AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL)
    )
);

CREATE TABLE listings (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    provider_id bigint NOT NULL,
    provider_role text GENERATED ALWAYS AS ('PROVIDER'::text) STORED,
    food_name text NOT NULL,
    servings integer NOT NULL CONSTRAINT listings_servings_check CHECK (servings > 0),
    food_type text NOT NULL,
    pickup_address text NOT NULL,
    pickup_latitude double precision NOT NULL,
    pickup_longitude double precision NOT NULL,
    pickup_start_at timestamptz NOT NULL,
    pickup_end_at timestamptz NOT NULL,
    safe_till timestamptz NOT NULL,
    mode text NOT NULL DEFAULT 'DONATE' CONSTRAINT listings_mode_check CHECK (mode = 'DONATE'),
    status text NOT NULL DEFAULT 'OPEN',

    CONSTRAINT listings_provider_fk FOREIGN KEY (provider_id, provider_role) REFERENCES users (id, role),
    CONSTRAINT listings_status_check CHECK (status IN ('OPEN', 'COMPLETED', 'CANCELLED', 'EXPIRED')),
    CONSTRAINT listings_coordinates_check CHECK (
        pickup_latitude BETWEEN -90 AND 90 AND pickup_longitude BETWEEN -180 AND 180
    ),
    CONSTRAINT listings_pickup_window_check CHECK (
        isfinite(pickup_start_at) AND isfinite(pickup_end_at) AND isfinite(safe_till)
        AND pickup_start_at < pickup_end_at AND pickup_end_at <= safe_till
    )
);

CREATE TABLE donation_offers (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    listing_id bigint NOT NULL REFERENCES listings (id),
    ngo_id bigint NOT NULL REFERENCES ngo_profiles (user_id),
    status text NOT NULL DEFAULT 'PENDING',
    offer_deadline_at timestamptz NOT NULL CONSTRAINT donation_offers_deadline_check CHECK (isfinite(offer_deadline_at)),
    agreed_pickup_start_at timestamptz,
    agreed_pickup_end_at timestamptz,
    responded_at timestamptz,

    CONSTRAINT donation_offers_listing_ngo_unique UNIQUE (listing_id, ngo_id),
    CONSTRAINT donation_offers_status_check CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'EXPIRED')),
    CONSTRAINT donation_offers_pickup_window_check CHECK (
        (agreed_pickup_start_at IS NULL AND agreed_pickup_end_at IS NULL)
        OR (agreed_pickup_start_at IS NOT NULL AND agreed_pickup_end_at IS NOT NULL
            AND isfinite(agreed_pickup_start_at) AND isfinite(agreed_pickup_end_at)
            AND agreed_pickup_start_at < agreed_pickup_end_at)
    ),
    CONSTRAINT donation_offers_acceptance_check CHECK (
        status <> 'ACCEPTED' OR (agreed_pickup_start_at IS NOT NULL AND responded_at IS NOT NULL)
    )
);

CREATE UNIQUE INDEX donation_offers_one_active_per_listing
    ON donation_offers (listing_id)
    WHERE status IN ('PENDING', 'ACCEPTED');
