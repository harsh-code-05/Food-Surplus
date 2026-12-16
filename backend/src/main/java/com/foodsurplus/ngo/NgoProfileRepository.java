package com.foodsurplus.ngo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * JDBC repository for {@code ngo_profiles} including atomic pending-to-reviewed transitions.
 */
@Repository
public class NgoProfileRepository {

    private static final String PROFILE_COLUMNS = """
            user_id, registration_number, contact_name, contact_email, contact_phone,
            address, latitude, longitude, member_count, max_servings_per_donation,
            accepted_food_type, daily_pickup_start, daily_pickup_end,
            verification_status, reviewed_by, reviewed_at
            """;

    private static final RowMapper<NgoProfileResponse> PROFILE_ROW_MAPPER = NgoProfileRepository::mapProfile;

    private final JdbcClient jdbc;

    public NgoProfileRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean existsByUserId(long userId) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM ngo_profiles WHERE user_id = ?
                )
                """)
                .param(userId)
                .query(Boolean.class)
                .single();
    }

    public boolean existsByRegistrationNumber(String registrationNumber) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM ngo_profiles WHERE registration_number = ?
                )
                """)
                .param(registrationNumber)
                .query(Boolean.class)
                .single();
    }

    public NgoProfileResponse insert(long userId, SubmitNgoProfileRequest request) {
        return jdbc.sql("""
                INSERT INTO ngo_profiles (
                    user_id, registration_number, contact_name, contact_email, contact_phone,
                    address, latitude, longitude, member_count, max_servings_per_donation,
                    accepted_food_type, daily_pickup_start, daily_pickup_end, verification_status
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING')
                RETURNING\s""" + PROFILE_COLUMNS)
                .params(
                        userId,
                        request.registrationNumber(),
                        request.contactName(),
                        request.contactEmail(),
                        request.contactPhone(),
                        request.address(),
                        request.latitude(),
                        request.longitude(),
                        request.memberCount(),
                        request.maxServingsPerDonation(),
                        request.acceptedFoodType(),
                        request.dailyPickupStart(),
                        request.dailyPickupEnd())
                .query(PROFILE_ROW_MAPPER)
                .single();
    }

    public Optional<NgoProfileResponse> findByUserId(long userId) {
        return jdbc.sql("SELECT " + PROFILE_COLUMNS + " FROM ngo_profiles WHERE user_id = ?")
                .param(userId)
                .query(PROFILE_ROW_MAPPER)
                .optional();
    }

    public List<NgoProfileResponse> findAll(VerificationStatus status) {
        if (status == null) {
            return jdbc.sql("SELECT " + PROFILE_COLUMNS + " FROM ngo_profiles ORDER BY user_id ASC")
                    .query(PROFILE_ROW_MAPPER)
                    .list();
        }
        return jdbc.sql("SELECT " + PROFILE_COLUMNS + """
                FROM ngo_profiles
                WHERE verification_status = ?
                ORDER BY user_id ASC
                """)
                .param(status.name())
                .query(PROFILE_ROW_MAPPER)
                .list();
    }

    /**
     * Atomically transitions a PENDING profile so concurrent admin reviews cannot overwrite one another.
     */
    public Optional<NgoProfileResponse> reviewIfPending(
            long ngoUserId,
            VerificationStatus targetStatus,
            long reviewerId) {
        return jdbc.sql("""
                UPDATE ngo_profiles
                SET verification_status = ?,
                    reviewed_by = ?,
                    reviewed_at = now()
                WHERE user_id = ?
                  AND verification_status = 'PENDING'
                RETURNING\s""" + PROFILE_COLUMNS)
                .params(targetStatus.name(), reviewerId, ngoUserId)
                .query(PROFILE_ROW_MAPPER)
                .optional();
    }

    public Optional<VerificationStatus> findStatusByUserId(long userId) {
        return jdbc.sql("""
                SELECT verification_status
                FROM ngo_profiles
                WHERE user_id = ?
                """)
                .param(userId)
                .query((rs, rowNum) -> VerificationStatus.valueOf(rs.getString("verification_status")))
                .optional();
    }

    /**
     * Loads APPROVED NGOs with enough capacity that have not yet received an offer for {@code listingId}.
     */
    public List<NgoMatchCandidate> findEligibleMatchingCandidates(long listingId, int requiredServings) {
        return jdbc.sql("""
                SELECT n.user_id, (SELECT display_name FROM users WHERE id = n.user_id) AS org_name, n.latitude, n.longitude, n.max_servings_per_donation,
                       n.accepted_food_type, n.daily_pickup_start, n.daily_pickup_end
                FROM ngo_profiles n
                WHERE n.verification_status = 'APPROVED'
                  AND n.max_servings_per_donation >= ?
                  AND NOT EXISTS (
                      SELECT 1 FROM donation_offers o
                      WHERE o.listing_id = ? AND o.ngo_id = n.user_id
                  )
                ORDER BY n.user_id ASC
                """)
                .params(requiredServings, listingId)
                .query((rs, rowNum) -> new NgoMatchCandidate(
                        rs.getLong("user_id"),
                        rs.getString("org_name"),
                        rs.getDouble("latitude"),
                        rs.getDouble("longitude"),
                        rs.getInt("max_servings_per_donation"),
                        rs.getString("accepted_food_type"),
                        rs.getObject("daily_pickup_start", LocalTime.class),
                        rs.getObject("daily_pickup_end", LocalTime.class)))
                .list();
    }

    private static NgoProfileResponse mapProfile(ResultSet rs, int rowNum) throws SQLException {
        OffsetDateTime reviewedAt = rs.getObject("reviewed_at", OffsetDateTime.class);
        return new NgoProfileResponse(
                rs.getLong("user_id"),
                rs.getString("registration_number"),
                rs.getString("contact_name"),
                rs.getString("contact_email"),
                rs.getString("contact_phone"),
                rs.getString("address"),
                rs.getDouble("latitude"),
                rs.getDouble("longitude"),
                rs.getInt("member_count"),
                rs.getInt("max_servings_per_donation"),
                rs.getString("accepted_food_type"),
                rs.getObject("daily_pickup_start", LocalTime.class),
                rs.getObject("daily_pickup_end", LocalTime.class),
                VerificationStatus.valueOf(rs.getString("verification_status")),
                rs.getObject("reviewed_by", Long.class),
                reviewedAt == null ? null : reviewedAt.toInstant());
    }
}
