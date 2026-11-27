package com.foodsurplus;

import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import com.foodsurplus.ngo.NgoProfileResponse;
import com.foodsurplus.ngo.SubmitNgoProfileRequest;
import com.foodsurplus.ngo.VerificationStatus;
import com.foodsurplus.security.AdminBootstrapProperties;
import com.foodsurplus.security.AdminBootstrapRunner;
import com.foodsurplus.security.JwtProperties;
import com.foodsurplus.user.UserRepository;
import com.foodsurplus.user.UserRole;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class AuthAndNgoVerificationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Autowired
    private JwtProperties jwtProperties;

    private final List<Long> createdUserIds = new ArrayList<>();

    @AfterEach
    void cleanUpDatabaseFixtures() {
        if (createdUserIds.isEmpty()) {
            return;
        }
        Long[] ids = createdUserIds.toArray(Long[]::new);
        jdbc.sql("DELETE FROM ngo_profiles WHERE user_id = ANY(?)").param(ids).update();
        jdbc.sql("DELETE FROM users WHERE id = ANY(?)").param(ids).update();
        createdUserIds.clear();
    }

    @Test
    void registersNormalizesEmailHashesPasswordRejectsDuplicatesAndLogsInWithJwt() throws Exception {
        String run = UUID.randomUUID().toString();
        String rawEmail = "  Provider." + run + "@Example.COM  ";
        String normalizedEmail = "provider." + run.toLowerCase() + "@example.com";
        String password = "SecretPass!123";

        String registerBody = """
                {
                  "email": "%s",
                  "password": "%s",
                  "displayName": "  Fresh Bakery  ",
                  "phone": " +91-9800000001 ",
                  "role": "PROVIDER"
                }
                """.formatted(rawEmail, password);

        String registerResponseJson = mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(normalizedEmail))
                .andExpect(jsonPath("$.displayName").value("Fresh Bakery"))
                .andExpect(jsonPath("$.role").value("PROVIDER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode registerNode = objectMapper.readTree(registerResponseJson);
        long userId = registerNode.get("id").asLong();
        createdUserIds.add(userId);

        String storedHash = jdbc.sql("SELECT password_hash FROM users WHERE id = ?")
                .param(userId)
                .query(String.class)
                .single();
        assertNotEquals(password, storedHash);
        assertTrue(storedHash.startsWith("$2"));
        assertTrue(passwordEncoder.matches(password, storedHash));

        // Duplicate email with different case must return 409 Conflict.
        String duplicateBody = """
                {
                  "email": "%s",
                  "password": "AnotherPass!123",
                  "displayName": "Duplicate Bakery",
                  "role": "PROVIDER"
                }
                """.formatted(normalizedEmail.toUpperCase());

        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(duplicateBody))
                .andExpect(status().isConflict());

        // Wrong password must fail with 401.
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "WrongPassword!99"
                                }
                                """.formatted(normalizedEmail)))
                .andExpect(status().isUnauthorized());

        // Valid login issues an expiring signed JWT.
        String loginResponseJson = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": " %s ",
                                  "password": "%s"
                                }
                                """.formatted(rawEmail.trim(), password)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(jwtProperties.expirationSeconds()))
                .andExpect(jsonPath("$.user.id").value(userId))
                .andExpect(jsonPath("$.user.role").value("PROVIDER"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        String token = objectMapper.readTree(loginResponseJson).get("accessToken").asString();
        var decoded = jwtDecoder.decode(token);
        assertEquals(String.valueOf(userId), decoded.getSubject());
        assertEquals("PROVIDER", decoded.getClaimAsString("role"));
        assertEquals(normalizedEmail, decoded.getClaimAsString("email"));
        assertNotNull(decoded.getExpiresAt());
        assertTrue(decoded.getExpiresAt().isAfter(decoded.getIssuedAt()));

        // PROVIDER token cannot access NGO or ADMIN endpoints.
        mockMvc.perform(get("/ngo/profile")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsPublicAdminRegistration() throws Exception {
        String email = "blocked-admin-" + UUID.randomUUID() + "@example.test";
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "AdminPassword!123",
                                  "displayName": "Sneaky Admin",
                                  "role": "ADMIN"
                                }
                                """.formatted(email)))
                .andExpect(status().isBadRequest());

        assertFalse(userRepository.existsByEmail(email));
    }

    @Test
    void rejectsNonAdminReviewRequestsAndInvalidTokens() throws Exception {
        String ngoEmail = "ngo-unauth-" + UUID.randomUUID() + "@example.test";
        long ngoId = registerUser(ngoEmail, "Password!123", "Community Kitchen", UserRole.NGO);
        String ngoToken = loginAndExtractToken(ngoEmail, "Password!123");

        String providerEmail = "provider-unauth-" + UUID.randomUUID() + "@example.test";
        registerUser(providerEmail, "Password!123", "City Diner", UserRole.PROVIDER);
        String providerToken = loginAndExtractToken(providerEmail, "Password!123");

        // Unauthenticated requests are rejected with 401.
        mockMvc.perform(get("/admin/ngos").param("status", "PENDING"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/admin/ngos/{id}/verification", ngoId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "APPROVED"}
                                """))
                .andExpect(status().isUnauthorized());

        // Non-admin roles are rejected with 403.
        mockMvc.perform(get("/admin/ngos").param("status", "PENDING")
                        .header("Authorization", "Bearer " + ngoToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/admin/ngos/{id}/verification", ngoId)
                        .header("Authorization", "Bearer " + ngoToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "APPROVED"}
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/admin/ngos").param("status", "PENDING")
                        .header("Authorization", "Bearer " + providerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/admin/ngos/{id}/verification", ngoId)
                        .header("Authorization", "Bearer " + providerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "APPROVED"}
                                """))
                .andExpect(status().isForbidden());

        // Expired and tampered JWTs are rejected with 401.
        String expiredToken = createExpiredToken(ngoId, ngoEmail, UserRole.NGO);
        mockMvc.perform(get("/ngo/profile")
                        .header("Authorization", "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized());

        int sigStart = ngoToken.lastIndexOf('.') + 1;
        char firstSigChar = ngoToken.charAt(sigStart);
        String tamperedToken = ngoToken.substring(0, sigStart)
                + (firstSigChar == 'A' ? 'B' : 'A')
                + ngoToken.substring(sigStart + 1);
        mockMvc.perform(get("/ngo/profile")
                        .header("Authorization", "Bearer " + tamperedToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void enforcesPendingToApprovedFlowAndPreApprovalTokenSeesUpdatedStatus() throws Exception {
        String ngoEmail = "ngo-flow-" + UUID.randomUUID() + "@example.test";
        long ngoId = registerUser(ngoEmail, "NgoPass!123", "Hope Shelter", UserRole.NGO);
        String preApprovalNgoToken = loginAndExtractToken(ngoEmail, "NgoPass!123");

        String adminEmail = "admin-flow-" + UUID.randomUUID() + "@example.test";
        long adminId = createBootstrappedAdmin(adminEmail, "AdminPass!123", "Review Admin");
        String adminToken = loginAndExtractToken(adminEmail, "AdminPass!123");

        // Invalid NGO profile fails validation with 400.
        var invalidProfile = new SubmitNgoProfileRequest(
                "REG-" + UUID.randomUUID(),
                "Alice Contact",
                "alice@hope.org",
                "+91-9000000001",
                "12 Main Road",
                95.0,
                72.88,
                10,
                50,
                "VEG",
                LocalTime.of(18, 0),
                LocalTime.of(10, 0));
        mockMvc.perform(post("/ngo/profile")
                        .header("Authorization", "Bearer " + preApprovalNgoToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidProfile)))
                .andExpect(status().isBadRequest());

        // Client attempts to spoof verificationStatus or userId are ignored/not persisted as APPROVED.
        String registrationNumber = "REG-" + UUID.randomUUID();
        String profilePayload = """
                {
                  "userId": 999999,
                  "verificationStatus": "APPROVED",
                  "registrationNumber": "%s",
                  "contactName": "Alice Contact",
                  "contactEmail": "Alice@Hope.org",
                  "contactPhone": "+91-9000000001",
                  "address": "12 Main Road",
                  "latitude": 19.0760,
                  "longitude": 72.8777,
                  "memberCount": 12,
                  "maxServingsPerDonation": 80,
                  "acceptedFoodType": "VEG",
                  "dailyPickupStart": "09:00:00",
                  "dailyPickupEnd": "18:00:00"
                }
                """.formatted(registrationNumber);

        mockMvc.perform(post("/ngo/profile")
                        .header("Authorization", "Bearer " + preApprovalNgoToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(profilePayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(ngoId))
                .andExpect(jsonPath("$.verificationStatus").value("PENDING"))
                .andExpect(jsonPath("$.contactEmail").value("alice@hope.org"))
                .andExpect(jsonPath("$.reviewedBy").doesNotExist())
                .andExpect(jsonPath("$.reviewedAt").doesNotExist());

        // Duplicate profile submission from same NGO returns 409.
        mockMvc.perform(post("/ngo/profile")
                        .header("Authorization", "Bearer " + preApprovalNgoToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(profilePayload))
                .andExpect(status().isConflict());

        // Duplicate registration number from another NGO returns 409.
        String secondNgoEmail = "ngo-dup-reg-" + UUID.randomUUID() + "@example.test";
        registerUser(secondNgoEmail, "NgoPass!123", "Second NGO", UserRole.NGO);
        String secondNgoToken = loginAndExtractToken(secondNgoEmail, "NgoPass!123");
        mockMvc.perform(post("/ngo/profile")
                        .header("Authorization", "Bearer " + secondNgoToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(profilePayload))
                .andExpect(status().isConflict());

        // NGO sees PENDING before admin review.
        mockMvc.perform(get("/ngo/profile")
                        .header("Authorization", "Bearer " + preApprovalNgoToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationStatus").value("PENDING"));

        // Admin views PENDING queue.
        String pendingQueueJson = mockMvc.perform(get("/admin/ngos")
                        .param("status", "PENDING")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        NgoProfileResponse[] pendingProfiles = objectMapper.readValue(pendingQueueJson, NgoProfileResponse[].class);
        assertTrue(List.of(pendingProfiles).stream().anyMatch(p -> p.userId().equals(ngoId)));

        // Admin approves the pending NGO.
        mockMvc.perform(patch("/admin/ngos/{id}/verification", ngoId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "APPROVED"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(ngoId))
                .andExpect(jsonPath("$.verificationStatus").value("APPROVED"))
                .andExpect(jsonPath("$.reviewedBy").value(adminId))
                .andExpect(jsonPath("$.reviewedAt").isNotEmpty());

        // Re-reviewing an already approved NGO returns 409 Conflict.
        mockMvc.perform(patch("/admin/ngos/{id}/verification", ngoId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "REJECTED"}
                                """))
                .andExpect(status().isConflict());

        // Pre-approval token immediately reflects APPROVED status from PostgreSQL.
        mockMvc.perform(get("/ngo/profile")
                        .header("Authorization", "Bearer " + preApprovalNgoToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(ngoId))
                .andExpect(jsonPath("$.verificationStatus").value("APPROVED"))
                .andExpect(jsonPath("$.reviewedBy").value(adminId))
                .andExpect(jsonPath("$.reviewedAt").isNotEmpty());
    }

    @Test
    void concurrentAdminReviewsAreAtomicAndCannotOverwriteEachOther() throws Exception {
        String ngoEmail = "ngo-race-" + UUID.randomUUID() + "@example.test";
        long ngoId = registerUser(ngoEmail, "NgoPass!123", "Race NGO", UserRole.NGO);
        String ngoToken = loginAndExtractToken(ngoEmail, "NgoPass!123");

        String adminOneEmail = "admin-race-1-" + UUID.randomUUID() + "@example.test";
        long adminOneId = createBootstrappedAdmin(adminOneEmail, "AdminPass!123", "Admin One");
        String adminOneToken = loginAndExtractToken(adminOneEmail, "AdminPass!123");

        String adminTwoEmail = "admin-race-2-" + UUID.randomUUID() + "@example.test";
        long adminTwoId = createBootstrappedAdmin(adminTwoEmail, "AdminPass!123", "Admin Two");
        String adminTwoToken = loginAndExtractToken(adminTwoEmail, "AdminPass!123");

        var validProfile = new SubmitNgoProfileRequest(
                "REG-" + UUID.randomUUID(),
                "Bob Contact",
                "bob@race.org",
                "+91-9000000002",
                "99 Harbor Street",
                19.1,
                72.9,
                8,
                60,
                "ALL",
                LocalTime.of(8, 0),
                LocalTime.of(16, 0));
        mockMvc.perform(post("/ngo/profile")
                        .header("Authorization", "Bearer " + ngoToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validProfile)))
                .andExpect(status().isCreated());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<Integer> approveTask = () -> {
                ready.countDown();
                start.await();
                return mockMvc.perform(patch("/admin/ngos/{id}/verification", ngoId)
                                .header("Authorization", "Bearer " + adminOneToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"status": "APPROVED"}
                                        """))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            };
            Callable<Integer> rejectTask = () -> {
                ready.countDown();
                start.await();
                return mockMvc.perform(patch("/admin/ngos/{id}/verification", ngoId)
                                .header("Authorization", "Bearer " + adminTwoToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"status": "REJECTED"}
                                        """))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            };

            Future<Integer> first = executor.submit(approveTask);
            Future<Integer> second = executor.submit(rejectTask);
            ready.await();
            start.countDown();

            int statusOne = first.get();
            int statusTwo = second.get();
            assertEquals(List.of(200, 409), List.of(statusOne, statusTwo).stream().sorted().toList());

            String finalProfileJson = mockMvc.perform(get("/ngo/profile")
                            .header("Authorization", "Bearer " + ngoToken))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getResponse()
                    .getContentAsString();
            NgoProfileResponse finalProfile = objectMapper.readValue(finalProfileJson, NgoProfileResponse.class);
            if (statusOne == 200) {
                assertEquals(VerificationStatus.APPROVED, finalProfile.verificationStatus());
                assertEquals(adminOneId, finalProfile.reviewedBy());
            } else {
                assertEquals(VerificationStatus.REJECTED, finalProfile.verificationStatus());
                assertEquals(adminTwoId, finalProfile.reviewedBy());
            }
        }
    }

    private long registerUser(String email, String password, String displayName, UserRole role) throws Exception {
        String json = mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "%s",
                                  "displayName": "%s",
                                  "role": "%s"
                                }
                                """.formatted(email, password, displayName, role.name())))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        long id = objectMapper.readTree(json).get("id").asLong();
        createdUserIds.add(id);
        return id;
    }

    private String loginAndExtractToken(String email, String password) throws Exception {
        String json = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "%s"
                                }
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(json).get("accessToken").asString();
    }

    private long createBootstrappedAdmin(String email, String password, String displayName) {
        var props = new AdminBootstrapProperties(true, email, password, displayName, null);
        new AdminBootstrapRunner(props, userRepository, passwordEncoder).bootstrapIfEnabled();
        long adminId = userRepository.findByEmail(email).orElseThrow().id();
        createdUserIds.add(adminId);
        return adminId;
    }

    private String createExpiredToken(long userId, String email, UserRole role) {
        Instant issuedAt = Instant.now().minusSeconds(600);
        Instant expiresAt = Instant.now().minusSeconds(300);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.issuer())
                .subject(String.valueOf(userId))
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .claim("email", email)
                .claim("role", role.name())
                .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }
}
