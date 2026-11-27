package com.foodsurplus.order;

/**
 * Lifecycle states constrained by {@code customer_orders_status_check} in PostgreSQL.
 */
public enum CustomerOrderStatus {
    RESERVED,
    PICKED_UP,
    CANCELLED
}
