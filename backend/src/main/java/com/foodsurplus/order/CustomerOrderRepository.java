package com.foodsurplus.order;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * JDBC repository for {@code customer_orders}.
 */
@Repository
public class CustomerOrderRepository {

    private static final String ORDER_RESPONSE_SELECT = """
            SELECT o.id AS order_id,
                   o.listing_id,
                   l.food_name,
                   COALESCE(p.kitchen_name, p.display_name) AS restaurant_name,
                   o.servings,
                   o.total_price_inr,
                   o.pickup_code,
                   o.status,
                   l.pickup_address,
                   l.pickup_start_at,
                   l.pickup_end_at,
                   CASE WHEN o.status='RESERVED' AND l.status='OPEN' AND l.mode='SELL'
                        THEN l.sell_until END AS cancel_until,
                   o.created_at,
                   o.picked_up_at
            FROM customer_orders o
            JOIN listings l ON l.id = o.listing_id
            JOIN users p ON p.id = l.provider_id
            """;

    private static final RowMapper<CustomerOrderRecord> RECORD_MAPPER = CustomerOrderRepository::mapRecord;
    private static final RowMapper<CustomerOrderResponse> RESPONSE_MAPPER = CustomerOrderRepository::mapResponse;

    private final JdbcClient jdbc;

    public CustomerOrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Inserts a RESERVED order unless {@code (listing_id, pickup_code)} collides, avoiding
     * PostgreSQL transaction abortion on rare pickup-code collisions.
     */
    public Optional<Long> insertReservedIfCodeFree(
            long listingId,
            long customerId,
            int servings,
            int totalPriceInr,
            String pickupCode,
            OffsetDateTime createdAt) {
        return jdbc.sql("""
                INSERT INTO customer_orders (
                    listing_id, customer_id, servings, total_price_inr, pickup_code, status, created_at
                )
                VALUES (?, ?, ?, ?, ?, 'RESERVED', ?)
                ON CONFLICT ON CONSTRAINT customer_orders_listing_pickup_code_unique DO NOTHING
                RETURNING id
                """)
                .params(listingId, customerId, servings, totalPriceInr, pickupCode, createdAt)
                .query(Long.class)
                .optional();
    }

    public Optional<CustomerOrderRecord> findByListingIdAndPickupCode(long listingId, String pickupCode) {
        return jdbc.sql("""
                SELECT id, listing_id, customer_id, servings, total_price_inr,
                       pickup_code, status, created_at, picked_up_at
                FROM customer_orders
                WHERE listing_id = ? AND pickup_code = ?
                """)
                .params(listingId, pickupCode)
                .query(RECORD_MAPPER)
                .optional();
    }

    public Optional<CustomerOrderRecord> ownedOrder(long id, long customerId) {
        return jdbc.sql("SELECT * FROM customer_orders WHERE id=? AND customer_id=?")
                .params(id, customerId).query(RECORD_MAPPER).optional();
    }

    public int cancel(long id, long customerId) {
        return jdbc.sql("UPDATE customer_orders SET status='CANCELLED' WHERE id=? AND customer_id=? AND status='RESERVED'")
                .params(id, customerId).update();
    }

    public int markPickedUp(long orderId, OffsetDateTime pickedUpAt) {
        return jdbc.sql("""
                UPDATE customer_orders
                SET status = 'PICKED_UP',
                    picked_up_at = ?
                WHERE id = ? AND status = 'RESERVED'
                """)
                .params(pickedUpAt, orderId)
                .update();
    }

    public boolean hasReservedOrdersForListing(long listingId) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM customer_orders
                    WHERE listing_id = ? AND status = 'RESERVED'
                )
                """)
                .param(listingId)
                .query(Boolean.class)
                .single();
    }

    public Optional<CustomerOrderResponse> findResponseById(long orderId) {
        return jdbc.sql(ORDER_RESPONSE_SELECT + " WHERE o.id = ?")
                .param(orderId)
                .query(RESPONSE_MAPPER)
                .optional();
    }

    public List<CustomerOrderResponse> findByCustomerId(long customerId) {
        return jdbc.sql(ORDER_RESPONSE_SELECT + """
                WHERE o.customer_id = ?
                ORDER BY o.created_at DESC, o.id DESC
                """)
                .param(customerId)
                .query(RESPONSE_MAPPER)
                .list();
    }

    private static CustomerOrderRecord mapRecord(ResultSet rs, int rowNum) throws SQLException {
        OffsetDateTime pickedUpAt = rs.getObject("picked_up_at", OffsetDateTime.class);
        return new CustomerOrderRecord(
                rs.getLong("id"),
                rs.getLong("listing_id"),
                rs.getLong("customer_id"),
                rs.getInt("servings"),
                rs.getInt("total_price_inr"),
                rs.getString("pickup_code"),
                CustomerOrderStatus.valueOf(rs.getString("status")),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                pickedUpAt == null ? null : pickedUpAt.toInstant());
    }

    private static CustomerOrderResponse mapResponse(ResultSet rs, int rowNum) throws SQLException {
        OffsetDateTime cancelUntil = rs.getObject("cancel_until", OffsetDateTime.class);
        OffsetDateTime pickedUpAt = rs.getObject("picked_up_at", OffsetDateTime.class);
        return new CustomerOrderResponse(
                rs.getLong("order_id"),
                rs.getLong("listing_id"),
                rs.getString("food_name"),
                rs.getString("restaurant_name"),
                rs.getInt("servings"),
                rs.getInt("total_price_inr"),
                rs.getString("pickup_code"),
                CustomerOrderStatus.valueOf(rs.getString("status")),
                rs.getString("pickup_address"),
                rs.getObject("pickup_start_at", OffsetDateTime.class).toInstant(),
                rs.getObject("pickup_end_at", OffsetDateTime.class).toInstant(),
                cancelUntil == null ? null : cancelUntil.toInstant(),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                pickedUpAt == null ? null : pickedUpAt.toInstant());
    }
}
