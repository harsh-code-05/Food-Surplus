package com.foodsurplus;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
class DonationOfferConstraintsTest {

    @Autowired
    private DataSource dataSource;

    @Test
    void blocksConflictingOffersAndKeepsExpiredHistory() throws SQLException {
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            var db = JdbcClient.create(new SingleConnectionDataSource(connection, true));
            try {
                long listing = createListing(db);
                long firstNgo = createNgo(db);
                long nextNgo = createNgo(db);
                long thirdNgo = createNgo(db);

                // An elapsed deadline still blocks another offer until the status changes.
                long firstOffer = createPendingOffer(db, listing, firstNgo, -1);
                assertUniqueViolation(connection, "donation_offers_one_active_per_listing",
                        () -> createPendingOffer(db, listing, nextNgo, 30));

                assertEquals(1, db.sql("""
                        UPDATE donation_offers SET status = 'EXPIRED'
                        WHERE id = ? AND status = 'PENDING' AND offer_deadline_at <= now()
                        """).param(firstOffer).update());
                long nextOffer = createPendingOffer(db, listing, nextNgo, 30);

                assertUniqueViolation(connection, "donation_offers_listing_ngo_unique", () -> db.sql("""
                        INSERT INTO donation_offers (listing_id, ngo_id, status, offer_deadline_at)
                        VALUES (?, ?, 'EXPIRED', now())
                        """).params(listing, firstNgo).update());

                assertEquals(1, db.sql("""
                        UPDATE donation_offers
                        SET status = 'ACCEPTED', responded_at = now(),
                            agreed_pickup_start_at = now() + interval '1 hour',
                            agreed_pickup_end_at = now() + interval '2 hours'
                        WHERE id = ? AND status = 'PENDING'
                        """).param(nextOffer).update());
                assertUniqueViolation(connection, "donation_offers_one_active_per_listing",
                        () -> createPendingOffer(db, listing, thirdNgo, 30));
                assertUniqueViolation(connection, "donation_offers_one_active_per_listing", () -> db.sql("""
                        INSERT INTO donation_offers (listing_id, ngo_id, status, offer_deadline_at,
                                                     agreed_pickup_start_at, agreed_pickup_end_at, responded_at)
                        VALUES (?, ?, 'ACCEPTED', now() + interval '30 minutes',
                                now() + interval '1 hour', now() + interval '2 hours', now())
                        """).params(listing, thirdNgo).update());

                assertEquals(List.of("EXPIRED", "ACCEPTED"), db.sql("""
                        SELECT status FROM donation_offers WHERE listing_id = ? ORDER BY id
                        """).param(listing).query(String.class).list());
            } finally {
                connection.rollback();
            }
        }
    }

    private static long createListing(JdbcClient db) {
        long provider = createAccount(db, "PROVIDER");
        return db.sql("""
                INSERT INTO listings (provider_id, food_name, servings, food_type, pickup_address,
                                      pickup_latitude, pickup_longitude, pickup_start_at, pickup_end_at, safe_till)
                VALUES (?, 'Rice', 20, 'VEG', 'Test pickup address', 19.07, 72.87,
                        now() + interval '1 hour', now() + interval '2 hours', now() + interval '2 hours')
                RETURNING id
                """).param(provider).query(Long.class).single();
    }

    private static long createNgo(JdbcClient db) {
        long account = createAccount(db, "NGO");
        db.sql("""
                INSERT INTO ngo_profiles (user_id, registration_number, contact_name, contact_email, contact_phone,
                                          address, latitude, longitude, member_count, max_servings_per_donation,
                                          accepted_food_type, daily_pickup_start, daily_pickup_end)
                VALUES (?, ?, 'Test Contact', 'contact@example.test', '12345', 'Test NGO address',
                        19.08, 72.88, 5, 50, 'VEG', time '09:00', time '17:00')
                """).params(account, UUID.randomUUID().toString()).update();
        return account;
    }

    private static long createAccount(JdbcClient db, String role) {
        return db.sql("""
                INSERT INTO users (email, password_hash, display_name, role)
                VALUES (?, 'fixture-hash', 'Test Account', ?) RETURNING id
                """).params(UUID.randomUUID() + "@example.test", role).query(Long.class).single();
    }

    private static long createPendingOffer(JdbcClient db, long listing, long ngo, int minutesUntilDeadline) {
        return db.sql("""
                INSERT INTO donation_offers (listing_id, ngo_id, offer_deadline_at)
                VALUES (?, ?, now() + ? * interval '1 minute') RETURNING id
                """).params(listing, ngo, minutesUntilDeadline).query(Long.class).single();
    }

    private static void assertUniqueViolation(Connection connection, String constraint, Executable insert)
            throws SQLException {
        var savepoint = connection.setSavepoint();
        try {
            var error = assertThrows(DuplicateKeyException.class, insert);
            var postgresError = assertInstanceOf(PSQLException.class, error.getMostSpecificCause());
            assertEquals("23505", postgresError.getSQLState());
            assertEquals(constraint, postgresError.getServerErrorMessage().getConstraint());
        } finally {
            connection.rollback(savepoint);
            connection.releaseSavepoint(savepoint);
        }
    }
}
