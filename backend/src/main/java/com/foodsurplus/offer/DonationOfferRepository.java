package com.foodsurplus.offer;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.foodsurplus.common.GeoDistance;
import com.foodsurplus.listing.FoodType;

/**
 * JDBC repository for creating, locking/updating, and querying {@code donation_offers}.
 */
@Repository
public class DonationOfferRepository {

    private static final String NGO_OFFER_SELECT = """
            SELECT o.id AS offer_id,
                   o.listing_id,
                   o.status,
                   o.offer_deadline_at,
                   o.agreed_pickup_start_at,
                   o.agreed_pickup_end_at,
                   o.pickup_code,
                   o.collected_at,
                   l.food_name,
                   l.food_type,
                   l.servings,
                   l.pickup_start_at,
                   l.pickup_end_at,
                   l.safe_till,
                   l.pickup_address,
                   l.pickup_latitude,
                   l.pickup_longitude,
                   n.latitude AS ngo_latitude,
                   n.longitude AS ngo_longitude,
                   COALESCE(p.kitchen_name, p.display_name) AS provider_display_name,
                   p.email AS provider_email,
                   p.phone AS provider_phone
            FROM donation_offers o
            JOIN listings l ON l.id = o.listing_id
            JOIN ngo_profiles n ON n.user_id = o.ngo_id
            JOIN users p ON p.id = l.provider_id
            """;

    private static final RowMapper<DonationOfferRecord> OFFER_ROW_MAPPER = DonationOfferRepository::mapOfferRecord;
    private static final RowMapper<NgoOfferResponse> NGO_OFFER_ROW_MAPPER = DonationOfferRepository::mapNgoOffer;

    private final JdbcClient jdbc;

    public DonationOfferRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean hasActiveOfferForListing(long listingId) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM donation_offers
                    WHERE listing_id = ? AND status IN ('PENDING', 'ACCEPTED')
                )
                """)
                .param(listingId)
                .query(Boolean.class)
                .single();
    }

    public Optional<Long> findListingIdByOfferId(long offerId) {
        return jdbc.sql("SELECT listing_id FROM donation_offers WHERE id = ?")
                .param(offerId)
                .query(Long.class)
                .optional();
    }

    public Optional<DonationOfferRecord> findById(long offerId) {
        return jdbc.sql("""
                SELECT id, listing_id, ngo_id, status, offer_deadline_at, pickup_code
                FROM donation_offers
                WHERE id = ?
                """)
                .param(offerId)
                .query(OFFER_ROW_MAPPER)
                .optional();
    }

    /**
     * Acquires a PostgreSQL row-level {@code FOR UPDATE} lock on the most recent offer for {@code listingId}.
     */
    public Optional<DonationOfferRecord> findLatestOfferForListingForUpdate(long listingId) {
        return jdbc.sql("""
                SELECT id, listing_id, ngo_id, status, offer_deadline_at, pickup_code
                FROM donation_offers
                WHERE listing_id = ?
                ORDER BY id DESC
                LIMIT 1
                FOR UPDATE
                """)
                .param(listingId)
                .query(OFFER_ROW_MAPPER)
                .optional();
    }

    public DonationOfferRecord insertPendingOffer(long listingId, long ngoId, OffsetDateTime offerDeadlineAt) {
        return jdbc.sql("""
                INSERT INTO donation_offers (listing_id, ngo_id, status, offer_deadline_at)
                VALUES (?, ?, 'PENDING', ?)
                RETURNING id, listing_id, ngo_id, status, offer_deadline_at, pickup_code
                """)
                .params(listingId, ngoId, offerDeadlineAt)
                .query(OFFER_ROW_MAPPER)
                .single();
    }

    public int markAccepted(
            long offerId,
            OffsetDateTime agreedPickupStartAt,
            OffsetDateTime agreedPickupEndAt,
            OffsetDateTime respondedAt,
            String pickupCode) {
        return jdbc.sql("""
                UPDATE donation_offers
                SET status = 'ACCEPTED',
                    agreed_pickup_start_at = ?,
                    agreed_pickup_end_at = ?,
                    responded_at = ?,
                    pickup_code = ?
                WHERE id = ? AND status = 'PENDING'
                """)
                .params(agreedPickupStartAt, agreedPickupEndAt, respondedAt, pickupCode, offerId)
                .update();
    }

    public int markCollected(long offerId, OffsetDateTime collectedAt) {
        return jdbc.sql("""
                UPDATE donation_offers
                SET status = 'COLLECTED',
                    collected_at = ?
                WHERE id = ? AND status = 'ACCEPTED'
                """)
                .params(collectedAt, offerId)
                .update();
    }

    public int markDeclined(long offerId, OffsetDateTime respondedAt) {
        return jdbc.sql("""
                UPDATE donation_offers
                SET status = 'DECLINED',
                    responded_at = ?
                WHERE id = ? AND status = 'PENDING'
                """)
                .params(respondedAt, offerId)
                .update();
    }

    public int markExpired(long offerId, OffsetDateTime respondedAt) {
        return jdbc.sql("""
                UPDATE donation_offers
                SET status = 'EXPIRED',
                    responded_at = ?
                WHERE id = ? AND status = 'PENDING'
                """)
                .params(respondedAt, offerId)
                .update();
    }

    public List<ExpiredOfferCandidate> findExpiredPendingOffers(OffsetDateTime now) {
        return jdbc.sql("""
                SELECT id, listing_id
                FROM donation_offers
                WHERE status = 'PENDING' AND offer_deadline_at <= ?
                ORDER BY id ASC
                """)
                .param(now)
                .query((rs, rowNum) -> new ExpiredOfferCandidate(rs.getLong("id"), rs.getLong("listing_id")))
                .list();
    }

    public Optional<NgoOfferResponse> findOfferForNgoById(long offerId) {
        return jdbc.sql(NGO_OFFER_SELECT + " WHERE o.id = ?")
                .param(offerId)
                .query(NGO_OFFER_ROW_MAPPER)
                .optional();
    }

    public List<NgoOfferResponse> findOffersForNgo(long ngoId) {
        return jdbc.sql(NGO_OFFER_SELECT + """
                WHERE o.ngo_id = ?
                ORDER BY o.id DESC
                """)
                .param(ngoId)
                .query(NGO_OFFER_ROW_MAPPER)
                .list();
    }

    private static DonationOfferRecord mapOfferRecord(ResultSet rs, int rowNum) throws SQLException {
        return new DonationOfferRecord(
                rs.getLong("id"),
                rs.getLong("listing_id"),
                rs.getLong("ngo_id"),
                OfferStatus.valueOf(rs.getString("status")),
                rs.getObject("offer_deadline_at", OffsetDateTime.class).toInstant(),
                rs.getString("pickup_code"));
    }

    private static NgoOfferResponse mapNgoOffer(ResultSet rs, int rowNum) throws SQLException {
        OfferStatus status = OfferStatus.valueOf(rs.getString("status"));
        double distanceKm = GeoDistance.haversineKm(
                rs.getDouble("pickup_latitude"),
                rs.getDouble("pickup_longitude"),
                rs.getDouble("ngo_latitude"),
                rs.getDouble("ngo_longitude"));

        // Exact pickup address, provider contact details, and pickup code stay hidden until acceptance.
        boolean revealHandoff = status == OfferStatus.ACCEPTED || status == OfferStatus.COLLECTED;
        String visiblePickupAddress = revealHandoff ? rs.getString("pickup_address") : null;
        Instant agreedStart = revealHandoff ? toInstant(rs.getObject("agreed_pickup_start_at", OffsetDateTime.class)) : null;
        Instant agreedEnd = revealHandoff ? toInstant(rs.getObject("agreed_pickup_end_at", OffsetDateTime.class)) : null;
        ProviderContactSummary providerContact = revealHandoff
                ? new ProviderContactSummary(
                        rs.getString("provider_display_name"),
                        rs.getString("provider_email"),
                        rs.getString("provider_phone"))
                : null;
        String visiblePickupCode = revealHandoff ? rs.getString("pickup_code") : null;
        Instant collectedAt = status == OfferStatus.COLLECTED
                ? toInstant(rs.getObject("collected_at", OffsetDateTime.class))
                : null;

        return new NgoOfferResponse(
                rs.getLong("offer_id"),
                rs.getLong("listing_id"),
                status,
                rs.getObject("offer_deadline_at", OffsetDateTime.class).toInstant(),
                distanceKm,
                rs.getString("food_name"),
                FoodType.valueOf(rs.getString("food_type")),
                rs.getInt("servings"),
                rs.getObject("pickup_start_at", OffsetDateTime.class).toInstant(),
                rs.getObject("pickup_end_at", OffsetDateTime.class).toInstant(),
                rs.getObject("safe_till", OffsetDateTime.class).toInstant(),
                visiblePickupAddress,
                agreedStart,
                agreedEnd,
                providerContact,
                visiblePickupCode,
                collectedAt);
    }

    private static Instant toInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    public record ExpiredOfferCandidate(long offerId, long listingId) {
    }
}
