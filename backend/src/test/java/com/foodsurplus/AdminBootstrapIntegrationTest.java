package com.foodsurplus;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.foodsurplus.security.AdminBootstrapProperties;
import com.foodsurplus.security.AdminBootstrapRunner;
import com.foodsurplus.user.UserRepository;
import com.foodsurplus.user.UserRole;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
class AdminBootstrapIntegrationTest {

    @Autowired
    private AdminBootstrapProperties defaultProperties;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcClient jdbc;

    private final List<Long> createdUserIds = new ArrayList<>();

    @AfterEach
    void cleanUpUsers() {
        if (createdUserIds.isEmpty()) {
            return;
        }
        Long[] ids = createdUserIds.toArray(Long[]::new);
        jdbc.sql("DELETE FROM users WHERE id = ANY(?)").param(ids).update();
        createdUserIds.clear();
    }

    @Test
    void bootstrapIsOptInAndIdempotentOnRerun() {
        assertFalse(defaultProperties.enabled());

        String disabledEmail = "disabled-admin-" + UUID.randomUUID() + "@example.test";
        var disabledRunner = new AdminBootstrapRunner(
                new AdminBootstrapProperties(false, disabledEmail, "AdminPass!123", "Disabled", null),
                userRepository,
                passwordEncoder);
        disabledRunner.bootstrapIfEnabled();
        assertFalse(userRepository.existsByEmail(disabledEmail));

        String rawEmail = "  Bootstrap.Admin." + UUID.randomUUID() + "@Example.TEST ";
        String normalizedEmail = rawEmail.trim().toLowerCase();
        var enabledRunner = new AdminBootstrapRunner(
                new AdminBootstrapProperties(true, rawEmail, "AdminPass!123", "Local Admin", null),
                userRepository,
                passwordEncoder);

        enabledRunner.bootstrapIfEnabled();
        var created = userRepository.findByEmail(normalizedEmail).orElseThrow();
        createdUserIds.add(created.id());
        assertEquals(UserRole.ADMIN, created.role());
        assertTrue(passwordEncoder.matches("AdminPass!123", created.passwordHash()));

        // Rerunning must succeed idempotently without creating duplicate rows.
        enabledRunner.bootstrapIfEnabled();
        int rowCount = jdbc.sql("SELECT count(*) FROM users WHERE lower(email) = ?")
                .param(normalizedEmail)
                .query(Integer.class)
                .single();
        assertEquals(1, rowCount);
    }

    @Test
    void bootstrapNeverPromotesExistingProviderOrNgoAccount() {
        String providerEmail = "existing-provider-" + UUID.randomUUID() + "@example.test";
        var provider = userRepository.insert(
                providerEmail,
                passwordEncoder.encode("ProviderPass!123"),
                "Existing Provider",
                null,
                UserRole.PROVIDER);
        createdUserIds.add(provider.id());

        var providerAttempt = new AdminBootstrapRunner(
                new AdminBootstrapProperties(true, providerEmail.toUpperCase(), "AdminPass!123", "Admin", null),
                userRepository,
                passwordEncoder);
        assertThrows(IllegalStateException.class, providerAttempt::bootstrapIfEnabled);
        assertEquals(UserRole.PROVIDER, userRepository.findById(provider.id()).orElseThrow().role());

        String ngoEmail = "existing-ngo-" + UUID.randomUUID() + "@example.test";
        var ngo = userRepository.insert(
                ngoEmail,
                passwordEncoder.encode("NgoPass!123"),
                "Existing NGO",
                null,
                UserRole.NGO);
        createdUserIds.add(ngo.id());

        var ngoAttempt = new AdminBootstrapRunner(
                new AdminBootstrapProperties(true, ngoEmail, "AdminPass!123", "Admin", null),
                userRepository,
                passwordEncoder);
        assertThrows(IllegalStateException.class, ngoAttempt::bootstrapIfEnabled);
        assertEquals(UserRole.NGO, userRepository.findById(ngo.id()).orElseThrow().role());
    }
}
