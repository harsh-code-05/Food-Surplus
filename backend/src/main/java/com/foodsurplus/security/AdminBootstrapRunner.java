package com.foodsurplus.security;

import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import com.foodsurplus.common.EmailNormalizer;
import com.foodsurplus.user.UserRepository;
import com.foodsurplus.user.UserRole;

/**
 * Opt-in startup bootstrapper that ensures a configured local ADMIN account exists without ever
 * promoting an existing PROVIDER or NGO account.
 */
@Component
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);
    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_BCRYPT_BYTES = 72;

    private final AdminBootstrapProperties properties;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AdminBootstrapRunner(
            AdminBootstrapProperties properties,
            UserRepository userRepository,
            PasswordEncoder passwordEncoder) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        bootstrapIfEnabled();
    }

    public void bootstrapIfEnabled() {
        if (!properties.enabled()) {
            return;
        }

        String email = EmailNormalizer.normalize(properties.email());
        if (!StringUtils.hasText(email) || !email.contains("@")) {
            throw new IllegalStateException("ADMIN_BOOTSTRAP_EMAIL must be a valid email when admin bootstrap is enabled");
        }

        String password = properties.password();
        if (!StringUtils.hasText(password)
                || password.length() < MIN_PASSWORD_LENGTH
                || password.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_BYTES) {
            throw new IllegalStateException(
                    "ADMIN_BOOTSTRAP_PASSWORD must be between 8 characters and 72 UTF-8 bytes when admin bootstrap is enabled");
        }

        String displayName = StringUtils.hasText(properties.displayName())
                ? properties.displayName().trim()
                : "Local Admin";
        String phone = StringUtils.hasText(properties.phone()) ? properties.phone().trim() : null;

        // Check before hashing/inserting to avoid touching non-ADMIN accounts, then use ON CONFLICT for concurrency safety.
        var existing = userRepository.findByEmail(email);
        if (existing.isPresent()) {
            verifyExistingIsAdmin(existing.get().role());
            return;
        }

        String passwordHash = passwordEncoder.encode(password);
        boolean inserted = userRepository.insertIfAbsent(email, passwordHash, displayName, phone, UserRole.ADMIN);
        if (inserted) {
            log.info("Bootstrapped local ADMIN account for configured email");
            return;
        }

        var raced = userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalStateException("Admin bootstrap conflict without visible row"));
        verifyExistingIsAdmin(raced.role());
    }

    private static void verifyExistingIsAdmin(UserRole existingRole) {
        if (existingRole != UserRole.ADMIN) {
            throw new IllegalStateException(
                    "Refusing admin bootstrap: configured email already belongs to a " + existingRole + " account");
        }
    }
}
