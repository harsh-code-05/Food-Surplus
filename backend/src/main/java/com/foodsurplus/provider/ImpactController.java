package com.foodsurplus.provider;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ImpactController {
    private final JdbcClient sql;
    public ImpactController(JdbcClient sql) { this.sql = sql; }

    public record Impact(long kitchens, long sold, long donated) {}

    @GetMapping("/admin/impact")
    public Impact impact() {
        return sql.sql("""
                SELECT (SELECT count(*) FROM users WHERE role = 'PROVIDER') AS kitchens,
                    (SELECT coalesce(sum(servings),0) FROM customer_orders WHERE status = 'PICKED_UP') AS sold,
                    (SELECT coalesce(sum(l.servings),0) FROM listings l WHERE EXISTS
                       (SELECT 1 FROM donation_offers d WHERE d.listing_id=l.id AND d.status='COLLECTED')) AS donated
                """).query(Impact.class).single();
    }
}
