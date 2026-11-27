package com.foodsurplus;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import com.foodsurplus.auth.GoogleIdTokenVerifier;
import com.foodsurplus.auth.GoogleUserClaims;
import com.foodsurplus.common.ApiException;
import com.foodsurplus.security.GoogleAuthProperties;
import com.foodsurplus.security.NimbusGoogleIdTokenVerifier;
import com.foodsurplus.user.UserRepository;
import com.foodsurplus.user.UserRole;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class GoogleAuthIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private UserRepository userRepository;

    @MockitoBean
    private GoogleIdTokenVerifier googleIdTokenVerifier;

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
    void newGoogleUserWithOmittedRoleCreatesCustomerAndIssuesWorkingJwt() throws Exception {
        String run = UUID.randomUUID().toString();
        String sub = "google-sub-cust-" + run;
        String rawEmail = "Aditi." + run + "@Example.COM";
        String normalizedEmail = rawEmail.toLowerCase();

        when(googleIdTokenVerifier.verify("token-customer-" + run))
                .thenReturn(new GoogleUserClaims(sub, rawEmail, true, "Aditi Sharma"));

        String responseJson = mockMvc.perform(post("/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "idToken": "token-customer-%s"
                                }
                                """.formatted(run)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.user.email").value(normalizedEmail))
                .andExpect(jsonPath("$.user.displayName").value("Aditi Sharma"))
                .andExpect(jsonPath("$.user.role").value("CUSTOMER"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode payload = objectMapper.readTree(responseJson);
        long userId = payload.get("user").get("id").asLong();
        createdUserIds.add(userId);
        String jwt = payload.get("accessToken").asString();

        var storedUser = userRepository.findById(userId).orElseThrow();
        assertNull(storedUser.passwordHash());
        assertEquals(sub, storedUser.googleSub());
        assertEquals(UserRole.CUSTOMER, storedUser.role());

        mockMvc.perform(get("/auth/me")
                        .header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(userId))
                .andExpect(jsonPath("$.email").value(normalizedEmail))
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
    }

    @Test
    void newGoogleUserRespectsExplicitProviderRoleAndRejectsAdminRole() throws Exception {
        String run = UUID.randomUUID().toString();
        String sub = "google-sub-prov-" + run;
        String email = "kitchen." + run + "@example.com";

        when(googleIdTokenVerifier.verify("token-provider-" + run))
                .thenReturn(new GoogleUserClaims(sub, email, true, "   "));

        mockMvc.perform(post("/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "idToken": "token-provider-%s",
                                  "role": "ADMIN"
                                }
                                """.formatted(run)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        assertTrue(userRepository.findByGoogleSub(sub).isEmpty());

        String responseJson = mockMvc.perform(post("/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "idToken": "token-provider-%s",
                                  "role": "PROVIDER"
                                }
                                """.formatted(run)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("PROVIDER"))
                .andExpect(jsonPath("$.user.displayName").value("kitchen." + run))
                .andReturn()
                .getResponse()
                .getContentAsString();

        long userId = objectMapper.readTree(responseJson).get("user").get("id").asLong();
        createdUserIds.add(userId);
    }

    @Test
    void existingPasswordNgoUserLinksGoogleSubAndPreservesNgoRole() throws Exception {
        String run = UUID.randomUUID().toString();
        String email = "ngo." + run + "@example.com";
        String password = "NgoPassword!123";

        String registeredJson = mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "%s",
                                  "displayName": "Hope Shelter",
                                  "role": "NGO"
                                }
                                """.formatted(email, password)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        long ngoUserId = objectMapper.readTree(registeredJson).get("id").asLong();
        createdUserIds.add(ngoUserId);
        assertNull(userRepository.findById(ngoUserId).orElseThrow().googleSub());

        String sub = "google-sub-ngo-" + run;
        when(googleIdTokenVerifier.verify("token-ngo-" + run))
                .thenReturn(new GoogleUserClaims(sub, "NGO." + run.toUpperCase() + "@EXAMPLE.COM", true, "Google Name"));

        mockMvc.perform(post("/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "idToken": "token-ngo-%s",
                                  "role": "CUSTOMER"
                                }
                                """.formatted(run)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.id").value(ngoUserId))
                .andExpect(jsonPath("$.user.role").value("NGO"))
                .andExpect(jsonPath("$.user.displayName").value("Hope Shelter"));

        var updatedUser = userRepository.findById(ngoUserId).orElseThrow();
        assertEquals(sub, updatedUser.googleSub());
        assertNotNull(updatedUser.passwordHash());
        assertEquals(UserRole.NGO, updatedUser.role());
    }

    @Test
    void googleOnlyUserPasswordLoginReturnsUnauthorizedWithoutServerError() throws Exception {
        String run = UUID.randomUUID().toString();
        String email = "googleonly." + run + "@example.com";

        when(googleIdTokenVerifier.verify("token-google-only-" + run))
                .thenReturn(new GoogleUserClaims("google-sub-only-" + run, email, true, "Google Only"));

        String createdJson = mockMvc.perform(post("/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "idToken": "token-google-only-%s"
                                }
                                """.formatted(run)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        createdUserIds.add(objectMapper.readTree(createdJson).get("user").get("id").asLong());

        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "AnyPassword!123"
                                }
                                """.formatted(email)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void invalidOrUnverifiedGoogleTokenReturnsUnauthorized() throws Exception {
        when(googleIdTokenVerifier.verify("bad-google-token"))
                .thenThrow(ApiException.unauthorized("Invalid Google token"));

        mockMvc.perform(post("/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "idToken": "bad-google-token"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        when(googleIdTokenVerifier.verify("unverified-google-token"))
                .thenReturn(new GoogleUserClaims("sub-unverified", "unverified@example.com", false, "Unverified"));

        mockMvc.perform(post("/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "idToken": "unverified-google-token"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void nimbusVerifierRejectsUnconfiguredClientIdAndMalformedTokens() {
        var unconfiguredVerifier = new NimbusGoogleIdTokenVerifier(
                new GoogleAuthProperties(""),
                Clock.systemUTC());
        ApiException unavailable = assertThrows(
                ApiException.class,
                () -> unconfiguredVerifier.verify("any-token"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unavailable.getStatus());

        var configuredVerifier = new NimbusGoogleIdTokenVerifier(
                new GoogleAuthProperties("test-client-id.apps.googleusercontent.com"),
                Clock.systemUTC());
        ApiException malformed = assertThrows(
                ApiException.class,
                () -> configuredVerifier.verify("not-a-jwt"));
        assertEquals(HttpStatus.UNAUTHORIZED, malformed.getStatus());
    }
}
