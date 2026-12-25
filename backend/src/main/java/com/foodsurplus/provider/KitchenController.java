package com.foodsurplus.provider;

import com.foodsurplus.common.ApiException;
import com.foodsurplus.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/provider/profile")
public class KitchenController {
    private final JdbcClient sql;

    public KitchenController(JdbcClient sql) { this.sql = sql; }

    public record Profile(@NotBlank @Size(max = 150) String name,
                          @NotBlank @Size(max = 500) String address,
                          @NotBlank @Pattern(regexp = "[+]?[0-9][0-9 -]{6,27}[0-9]") String phone,
                          @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
                          @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude) {}

    private static final String FIELDS = """
            coalesce(kitchen_name, display_name) AS name, coalesce(kitchen_address, '') AS address,
            coalesce(phone, '') AS phone, kitchen_lat AS latitude, kitchen_lng AS longitude
            """;

    @GetMapping
    public Profile read(JwtAuthenticationToken auth) {
        return sql.sql("SELECT " + FIELDS + " FROM users WHERE id = ? AND role = 'PROVIDER'")
                .param(AuthenticatedUser.extractUserId(auth)).query(Profile.class).optional()
                .orElseThrow(() -> ApiException.notFound("Kitchen not found"));
    }

    @PutMapping
    public Profile save(JwtAuthenticationToken auth, @Valid @RequestBody Profile body) {
        return sql.sql("""
                UPDATE users SET kitchen_name = ?, kitchen_address = ?, phone = ?, kitchen_lat = ?, kitchen_lng = ?
                WHERE id = ? AND role = 'PROVIDER' RETURNING
                """ + FIELDS)
                .params(body.name().trim(), body.address().trim(), body.phone().trim(), body.latitude(),
                        body.longitude(), AuthenticatedUser.extractUserId(auth))
                .query(Profile.class).optional().orElseThrow(() -> ApiException.notFound("Kitchen not found"));
    }
}
