package com.foodsurplus.listing;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.foodsurplus.offer.OfferStatus;

/**
 * JDBC repository for the {@code listings} table, including row-level locking, nearby SELL search,
 * SELL-to-DONATE fallback conversion, and matched NGO views.
 */
@Repository
public class ListingRepository {

    private static final String LISTING_COLUMNS = """
            id, provider_id, food_name, servings, food_type,
            pickup_address, pickup_latitude, pickup_longitude,
            pickup_start_at, pickup_end_at, safe_till,
            mode, status, created_at,
            discounted_price_inr, remaining_servings, sell_until, original_price_inr, prepared_at, photo_data, auto_donate
            """;

    private static final String LISTING_WITH_MATCH_SELECT = """
            SELECT l.id, l.provider_id, l.food_name, l.servings, l.food_type,
                   l.pickup_address, l.pickup_latitude, l.pickup_longitude,
                   l.pickup_start_at, l.pickup_end_at, l.safe_till,
                   l.mode, l.status, l.created_at,
                   l.discounted_price_inr, l.remaining_servings, l.sell_until,
                   EXISTS (SELECT 1 FROM customer_orders c
                           WHERE c.listing_id = l.id AND c.status = 'RESERVED') AS has_reserved_orders,
                   l.original_price_inr, l.prepared_at, l.photo_data, l.auto_donate,
                   o.ngo_id AS matched_ngo_id,
                   u.display_name AS matched_ngo_org_name,
                   n.contact_name AS matched_ngo_contact_name,
                   n.contact_email AS matched_ngo_contact_email,
                   n.contact_phone AS matched_ngo_contact_phone,
                   o.status AS matched_offer_status,
                   o.agreed_pickup_start_at,
                   o.agreed_pickup_end_at,
                   o.collected_at AS matched_offer_collected_at
            FROM listings l
            LEFT JOIN donation_offers o
                   ON o.listing_id = l.id AND o.status IN ('ACCEPTED', 'COLLECTED')
            LEFT JOIN ngo_profiles n
                   ON n.user_id = o.ngo_id
            LEFT JOIN users u
                   ON u.id = n.user_id
            """;

    private static final RowMapper<ListingResponse> BASE_LISTING_ROW_MAPPER =
            (rs, rowNum) -> mapListing(rs, false);
    private static final RowMapper<ListingResponse> LISTING_WITH_MATCH_ROW_MAPPER =
            (rs, rowNum) -> mapListing(rs, true);

    private final JdbcClient jdbc;

    public ListingRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public ListingResponse insert(long providerId, CreateListingRequest request) {
        boolean isSell = request.mode() == ListingMode.SELL;
        Integer remainingServings = isSell ? request.servings() : null;
        return jdbc.sql("""
                INSERT INTO listings (
                    provider_id, food_name, servings, food_type,
                    pickup_address, pickup_latitude, pickup_longitude,
                    pickup_start_at, pickup_end_at, safe_till,
                    mode, status,
                    discounted_price_inr, remaining_servings, sell_until, original_price_inr, prepared_at, photo_data, auto_donate
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'OPEN', ?, ?, ?, ?, ?, ?, ?)
                RETURNING\s""" + LISTING_COLUMNS)
                .params(
                        providerId,
                        request.foodName(),
                        request.servings(),
                        request.foodType().name(),
                        request.pickupAddress(),
                        request.pickupLatitude(),
                        request.pickupLongitude(),
                        request.pickupStartAt(),
                        request.pickupEndAt(),
                        request.safeTill(),
                        request.mode().name(),
                        request.discountedPriceInr(),
                        remainingServings,
                        request.sellUntil(), request.originalPriceInr(), request.preparedAt(),
                        request.photoData(), request.autoDonate())
                .query(BASE_LISTING_ROW_MAPPER)
                .single();
    }

    public Optional<ListingResponse> findById(long listingId) {
        return jdbc.sql(LISTING_WITH_MATCH_SELECT + " WHERE l.id = ?")
                .param(listingId)
                .query(LISTING_WITH_MATCH_ROW_MAPPER)
                .optional();
    }

    /**
     * Acquires a PostgreSQL row-level {@code FOR UPDATE} lock on the {@code listings} row.
     */
    public Optional<ListingResponse> findByIdForUpdate(long listingId) {
        return jdbc.sql("SELECT " + LISTING_COLUMNS + " FROM listings WHERE id = ? FOR UPDATE")
                .param(listingId)
                .query(BASE_LISTING_ROW_MAPPER)
                .optional();
    }

    public List<ListingResponse> findByProviderId(long providerId) {
        return jdbc.sql(LISTING_WITH_MATCH_SELECT + """
                WHERE l.provider_id = ?
                ORDER BY l.created_at DESC, l.id DESC
                """)
                .param(providerId)
                .query(LISTING_WITH_MATCH_ROW_MAPPER)
                .list();
    }

    public List<NearbyListingResponse> findNearbyOpenSellListings(
            OffsetDateTime now,
            double lat,
            double lng,
            double radiusKm) {
        return jdbc.sql("""
                WITH nearby_candidates AS (
                    SELECT l.id AS listing_id,
                           COALESCE(u.kitchen_name, u.display_name) AS restaurant_name,
                           l.food_name,
                           l.food_type,
                           l.original_price_inr, l.prepared_at, l.photo_data, l.safe_till,
                           l.discounted_price_inr,
                           l.remaining_servings,
                           l.pickup_start_at,
                           l.pickup_end_at,
                           l.sell_until,
                           (
                               CAST(6371.0 AS double precision) * acos(
                                   least(
                                       CAST(1.0 AS double precision),
                                       greatest(
                                           CAST(-1.0 AS double precision),
                                           cos(radians(:lat)) * cos(radians(l.pickup_latitude))
                                               * cos(radians(l.pickup_longitude) - radians(:lng))
                                               + sin(radians(:lat)) * sin(radians(l.pickup_latitude))
                                       )
                                   )
                               )
                           ) AS distance_km
                    FROM listings l
                    JOIN users u ON u.id = l.provider_id
                    WHERE l.mode = 'SELL'
                      AND l.status = 'OPEN'
                      AND l.remaining_servings > 0
                      AND l.sell_until > :now
                      AND l.pickup_end_at > :now
                )
                SELECT listing_id,
                       restaurant_name,
                       food_name,
                       food_type,
                       original_price_inr, prepared_at, photo_data, safe_till,
                       discounted_price_inr,
                       remaining_servings,
                       distance_km,
                       pickup_start_at,
                       pickup_end_at,
                       sell_until
                FROM nearby_candidates
                WHERE distance_km <= :radiusKm
                ORDER BY distance_km ASC, listing_id ASC
                """)
                .param("lat", lat)
                .param("lng", lng)
                .param("now", now)
                .param("radiusKm", radiusKm)
                .query((rs, rowNum) -> new NearbyListingResponse(
                        rs.getLong("listing_id"),
                        rs.getString("restaurant_name"),
                        rs.getString("food_name"),
                        rs.getObject("original_price_inr", Integer.class),
                        rs.getTimestamp("prepared_at") == null ? null : rs.getTimestamp("prepared_at").toInstant(),
                        rs.getString("photo_data"),
                        rs.getTimestamp("safe_till").toInstant(),
                        FoodType.valueOf(rs.getString("food_type")),
                        rs.getInt("discounted_price_inr"),
                        rs.getInt("remaining_servings"),
                        rs.getDouble("distance_km"),
                        rs.getObject("pickup_start_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("pickup_end_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("sell_until", OffsetDateTime.class).toInstant()))
                .list();
    }

    public List<Long> findExpiredOpenSellListingIds(OffsetDateTime now) {
        return jdbc.sql("""
                SELECT id
                FROM listings
                WHERE mode = 'SELL'
                  AND status = 'OPEN'
                  AND sell_until <= ?
                ORDER BY id ASC
                """)
                .param(now)
                .query(Long.class)
                .list();
    }

    /**
     * Converts a SELL listing with unsold servings into an OPEN DONATE listing, clearing SELL-only fields
     * to satisfy {@code listings_sell_fields_check}.
     */
    public Optional<ListingResponse> convertSellToDonate(long listingId) {
        return jdbc.sql("""
                UPDATE listings
                SET mode = 'DONATE',
                    servings = remaining_servings,
                    original_price_inr = NULL,
                    discounted_price_inr = NULL,
                    remaining_servings = NULL,
                    sell_until = NULL
                WHERE id = ?
                  AND mode = 'SELL'
                  AND status = 'OPEN'
                  AND remaining_servings > 0
                RETURNING\s""" + LISTING_COLUMNS)
                .param(listingId)
                .query(BASE_LISTING_ROW_MAPPER)
                .optional();
    }

    public int restoreServings(long id, int quantity) {
        return jdbc.sql("""
                UPDATE listings SET remaining_servings=remaining_servings+?
                WHERE id=? AND mode='SELL' AND status='OPEN' AND remaining_servings <= servings-?
                """).params(quantity, id, quantity).update();
    }

    public int decrementRemainingServings(long listingId, int requestedServings) {
        return jdbc.sql("""
                UPDATE listings
                SET remaining_servings = remaining_servings - ?
                WHERE id = ?
                  AND mode = 'SELL'
                  AND status = 'OPEN'
                  AND remaining_servings >= ?
                """)
                .params(requestedServings, listingId, requestedServings)
                .update();
    }

    // Both pickup paths hold the listing lock. A partial handoff must leave the other path open.
    public void completeIfFulfilled(long listingId) {
        jdbc.sql("""
                UPDATE listings
                SET status = 'COMPLETED'
                WHERE id = ? AND status = 'OPEN'
                  AND NOT EXISTS (SELECT 1 FROM customer_orders c
                                  WHERE c.listing_id = listings.id AND c.status = 'RESERVED')
                  AND ((mode = 'SELL' AND remaining_servings = 0)
                       OR (mode = 'DONATE' AND EXISTS (
                           SELECT 1 FROM donation_offers o
                           WHERE o.listing_id = listings.id AND o.status = 'COLLECTED')))
                """)
                .param(listingId)
                .update();
    }

    public int markExpired(long listingId) {
        return jdbc.sql("""
                UPDATE listings
                SET status = 'EXPIRED'
                WHERE id = ? AND status = 'OPEN'
                """)
                .param(listingId)
                .update();
    }

    private static ListingResponse mapListing(ResultSet rs, boolean includeMatchedNgo) throws SQLException {
        MatchedNgoSummary matchedNgo = null;
        if (includeMatchedNgo) {
            Long matchedNgoId = rs.getObject("matched_ngo_id", Long.class);
            if (matchedNgoId != null) {
                OffsetDateTime collectedAt = rs.getObject("matched_offer_collected_at", OffsetDateTime.class);
                matchedNgo = new MatchedNgoSummary(
                        matchedNgoId,
                        rs.getString("matched_ngo_org_name"),
                        rs.getString("matched_ngo_contact_name"),
                        rs.getString("matched_ngo_contact_email"),
                        rs.getString("matched_ngo_contact_phone"),
                        OfferStatus.valueOf(rs.getString("matched_offer_status")),
                        rs.getObject("agreed_pickup_start_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("agreed_pickup_end_at", OffsetDateTime.class).toInstant(),
                        collectedAt == null ? null : collectedAt.toInstant());
            }
        }
        OffsetDateTime sellUntil = rs.getObject("sell_until", OffsetDateTime.class);
        return new ListingResponse(
                rs.getLong("id"),
                rs.getLong("provider_id"),
                rs.getString("food_name"),
                rs.getInt("servings"),
                rs.getObject("original_price_inr", Integer.class),
                rs.getTimestamp("prepared_at") == null ? null : rs.getTimestamp("prepared_at").toInstant(),
                rs.getString("photo_data"),
                rs.getBoolean("auto_donate"),
                FoodType.valueOf(rs.getString("food_type")),
                rs.getString("pickup_address"),
                rs.getDouble("pickup_latitude"),
                rs.getDouble("pickup_longitude"),
                rs.getObject("pickup_start_at", OffsetDateTime.class).toInstant(),
                rs.getObject("pickup_end_at", OffsetDateTime.class).toInstant(),
                rs.getObject("safe_till", OffsetDateTime.class).toInstant(),
                ListingMode.valueOf(rs.getString("mode")),
                ListingStatus.valueOf(rs.getString("status")),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("discounted_price_inr", Integer.class),
                rs.getObject("remaining_servings", Integer.class),
                sellUntil == null ? null : sellUntil.toInstant(),
                includeMatchedNgo && rs.getBoolean("has_reserved_orders"),
                matchedNgo);
    }
}
