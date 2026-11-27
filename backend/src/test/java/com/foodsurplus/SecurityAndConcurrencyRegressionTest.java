package com.foodsurplus;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import com.foodsurplus.listing.CreateListingRequest;
import com.foodsurplus.listing.FoodType;
import com.foodsurplus.listing.ListingMode;
import com.foodsurplus.listing.ListingResponse;
import com.foodsurplus.ngo.SubmitNgoProfileRequest;
import com.foodsurplus.offer.NgoOfferResponse;
import com.foodsurplus.order.CreateCustomerOrderRequest;
import com.foodsurplus.order.CustomerOrderResponse;
import com.foodsurplus.security.AdminBootstrapProperties;
import com.foodsurplus.security.AdminBootstrapRunner;
import com.foodsurplus.user.UserRepository;
import com.foodsurplus.user.UserRole;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = "app.scheduler.enabled=false")
@AutoConfigureMockMvc
class SecurityAndConcurrencyRegressionTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final double LAT = 26.4833;
    private static final double LON = 80.3167;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoSpyBean
    private Clock clock;

    private final List<Long> createdUserIds = new ArrayList<>();

    @AfterEach
    void cleanUpFixtures() {
        Mockito.reset(clock);
        if (createdUserIds.isEmpty()) {
            return;
        }
        Long[] ids = createdUserIds.toArray(Long[]::new);
        jdbc.sql("""
                DELETE FROM customer_orders
                WHERE customer_id = ANY(?)
                   OR listing_id IN (SELECT id FROM listings WHERE provider_id = ANY(?))
                """).params(ids, ids).update();
        jdbc.sql("""
                DELETE FROM donation_offers
                WHERE ngo_id = ANY(?)
                   OR listing_id IN (SELECT id FROM listings WHERE provider_id = ANY(?))
                """).params(ids, ids).update();
        jdbc.sql("DELETE FROM listings WHERE provider_id = ANY(?)").param(ids).update();
        jdbc.sql("DELETE FROM ngo_profiles WHERE user_id = ANY(?)").param(ids).update();
        jdbc.sql("DELETE FROM users WHERE id = ANY(?)").param(ids).update();
        createdUserIds.clear();
    }

    @Test
    void rejectsOfferAcceptAndDeclineAtExactExpiryBoundary() throws Exception {
        String adminToken = createAndLoginAdmin();
        var provider = createAndLoginUser(UserRole.PROVIDER, "Boundary Kitchen");
        var ngo = createApprovedNgo(adminToken, "Boundary NGO");

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        Instant startClock = futureDay.atTime(10, 0).atZone(IST).toInstant();
        when(clock.instant()).thenReturn(startClock);

        createListing(provider.token(), ListingMode.DONATE, 15, null, futureDay);
        NgoOfferResponse[] offers = objectMapper.readValue(
                mockMvc.perform(get("/ngo/offers")
                                .header("Authorization", "Bearer " + ngo.token()))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(),
                NgoOfferResponse[].class);
        assertEquals(1, offers.length);
        long offerId = offers[0].offerId();

        // Advance clock to exact offer.expiresAt() boundary: now >= expiresAt must reject with 409.
        when(clock.instant()).thenReturn(offers[0].expiresAt());

        mockMvc.perform(post("/ngo/offers/{offerId}/accept", offerId)
                        .header("Authorization", "Bearer " + ngo.token()))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/ngo/offers/{offerId}/decline", offerId)
                        .header("Authorization", "Bearer " + ngo.token()))
                .andExpect(status().isConflict());
    }

    @Test
    void blocksCrossProviderCompleteAndVerifyPickupAccess() throws Exception {
        var providerA = createAndLoginUser(UserRole.PROVIDER, "Owner Kitchen");
        var providerB = createAndLoginUser(UserRole.PROVIDER, "Other Kitchen");
        var customer = createAndLoginUser(UserRole.CUSTOMER, "Buyer");

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        when(clock.instant()).thenReturn(futureDay.atTime(10, 0).atZone(IST).toInstant());

        ListingResponse sellListing = createListing(providerA.token(), ListingMode.SELL, 4, 80, futureDay);

        String orderJson = mockMvc.perform(post("/customer/orders")
                        .header("Authorization", "Bearer " + customer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCustomerOrderRequest(sellListing.id(), 2))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        CustomerOrderResponse order = objectMapper.readValue(orderJson, CustomerOrderResponse.class);

        mockMvc.perform(post("/provider/listings/{listingId}/orders/verify-pickup", sellListing.id())
                        .header("Authorization", "Bearer " + providerB.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pickupCode": "%s"}
                                """.formatted(order.pickupCode())))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/provider/listings/{listingId}/complete", sellListing.id())
                        .header("Authorization", "Bearer " + providerB.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pickupCode": "ABC234"}
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    void preventsConcurrentMultiServingOversellUnderRowLock() throws Exception {
        var provider = createAndLoginUser(UserRole.PROVIDER, "Concurrency Cafe");
        List<UserAccount> customers = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            customers.add(createAndLoginUser(UserRole.CUSTOMER, "Buyer " + i));
        }

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        when(clock.instant()).thenReturn(futureDay.atTime(10, 0).atZone(IST).toInstant());

        ListingResponse listing = createListing(provider.token(), ListingMode.SELL, 5, 65, futureDay);

        CountDownLatch ready = new CountDownLatch(5);
        CountDownLatch start = new CountDownLatch(1);
        List<ReserveAttempt> results = new ArrayList<>();
        try (var executor = Executors.newFixedThreadPool(5)) {
            List<Callable<ReserveAttempt>> tasks = customers.stream()
                    .map(c -> (Callable<ReserveAttempt>) () -> {
                        ready.countDown();
                        start.await();
                        var res = mockMvc.perform(post("/customer/orders")
                                        .header("Authorization", "Bearer " + c.token())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(
                                                new CreateCustomerOrderRequest(listing.id(), 2))))
                                .andReturn().getResponse();
                        CustomerOrderResponse body = res.getStatus() == 201
                                ? objectMapper.readValue(res.getContentAsString(), CustomerOrderResponse.class)
                                : null;
                        return new ReserveAttempt(res.getStatus(), body);
                    })
                    .toList();

            List<Future<ReserveAttempt>> futures = tasks.stream()
                    .map(executor::submit)
                    .toList();
            ready.await();
            start.countDown();
            for (var f : futures) {
                results.add(f.get());
            }
        }
        long createdCount = results.stream().filter(r -> r.status == 201).count();
        long conflictCount = results.stream().filter(r -> r.status == 409).count();
        assertEquals(2L, createdCount);
        assertEquals(3L, conflictCount);

        Set<String> codes = results.stream()
                .filter(r -> r.order != null)
                .map(r -> r.order.pickupCode())
                .collect(Collectors.toSet());
        assertEquals(2, codes.size());
        results.stream()
                .filter(r -> r.order != null)
                .forEach(r -> {
                    assertEquals(2, r.order.servings());
                    assertEquals(130, r.order.totalPriceInr());
                });

        ListingResponse[] listings = objectMapper.readValue(
                mockMvc.perform(get("/provider/listings")
                                .header("Authorization", "Bearer " + provider.token()))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(),
                ListingResponse[].class);
        assertEquals(1, listings[0].remainingServings());
    }

    @Test
    void returnsStructuredJsonForUnsupportedMethodsAndUnknownEndpoints() throws Exception {
        var customer = createAndLoginUser(UserRole.CUSTOMER, "Error Shape User");

        mockMvc.perform(delete("/auth/me")
                        .header("Authorization", "Bearer " + customer.token()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.message").value("HTTP method not supported"));

        mockMvc.perform(get("/nonexistent-endpoint-check")
                        .header("Authorization", "Bearer " + customer.token()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Endpoint not found"));
    }

    private ListingResponse createListing(
            String providerToken,
            ListingMode mode,
            int servings,
            Integer priceInr,
            LocalDate day) throws Exception {
        OffsetDateTime start = day.atTime(10, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime sellUntil = mode == ListingMode.SELL ? day.atTime(13, 0).atZone(IST).toOffsetDateTime() : null;
        OffsetDateTime end = day.atTime(15, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime safeTill = day.atTime(16, 0).atZone(IST).toOffsetDateTime();

        var request = new CreateListingRequest(
                "Masala Dosa Trays", servings, FoodType.VEG, "100 Main Market", LAT, LON,
                start, end, safeTill, mode, priceInr, sellUntil);
        String json = mockMvc.perform(post("/listings")
                        .header("Authorization", "Bearer " + providerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readValue(json, ListingResponse.class);
    }

    private UserAccount createApprovedNgo(String adminToken, String name) throws Exception {
        var ngo = createAndLoginUser(UserRole.NGO, name);
        var request = new SubmitNgoProfileRequest(
                "REG-" + UUID.randomUUID(), "Lead", "lead-" + UUID.randomUUID() + "@example.test",
                "+91-9800000099", "NGO Lane", LAT, LON, 10, 50, "ALL",
                LocalTime.of(9, 0), LocalTime.of(18, 0));
        mockMvc.perform(post("/ngo/profile")
                        .header("Authorization", "Bearer " + ngo.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());
        mockMvc.perform(patch("/admin/ngos/{id}/verification", ngo.userId())
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "APPROVED"}
                                """))
                .andExpect(status().isOk());
        return ngo;
    }

    private String createAndLoginAdmin() throws Exception {
        String email = "admin-reg-" + UUID.randomUUID() + "@example.test";
        var props = new AdminBootstrapProperties(true, email, "AdminPass!123", "Reg Admin", null);
        new AdminBootstrapRunner(props, userRepository, passwordEncoder).bootstrapIfEnabled();
        createdUserIds.add(userRepository.findByEmail(email).orElseThrow().id());
        return loginAndExtractToken(email, "AdminPass!123");
    }

    private UserAccount createAndLoginUser(UserRole role, String displayName) throws Exception {
        String email = role.name().toLowerCase() + "-reg-" + UUID.randomUUID() + "@example.test";
        String json = mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "UserPass!123",
                                  "displayName": "%s",
                                  "role": "%s"
                                }
                                """.formatted(email, displayName, role.name())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long id = objectMapper.readTree(json).get("id").asLong();
        createdUserIds.add(id);
        return new UserAccount(id, loginAndExtractToken(email, "UserPass!123"));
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
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("accessToken").asString();
    }

    private record UserAccount(long userId, String token) {
    }

    private record ReserveAttempt(int status, CustomerOrderResponse order) {
    }
}
