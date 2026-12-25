package com.foodsurplus;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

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
import com.foodsurplus.listing.ListingStatus;
import com.foodsurplus.ngo.SubmitNgoProfileRequest;
import com.foodsurplus.offer.DonationOfferTimeoutService;
import com.foodsurplus.order.CreateCustomerOrderRequest;
import com.foodsurplus.order.CustomerOrderResponse;
import com.foodsurplus.order.CustomerOrderStatus;
import com.foodsurplus.security.AdminBootstrapProperties;
import com.foodsurplus.security.AdminBootstrapRunner;
import com.foodsurplus.user.UserRepository;
import com.foodsurplus.user.UserRole;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = "app.scheduler.enabled=false")
@AutoConfigureMockMvc
class CustomerOrderIntegrationTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final double LAT = 19.0760;
    private static final double LON = 72.8777;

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

    @Autowired
    private DonationOfferTimeoutService timeoutService;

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
    void reservesSellServingsVerifiesPickupAndRejectsReuse() throws Exception {
        var provider = createAndLoginUser(UserRole.PROVIDER, "Marine Cafe");
        var customer = createAndLoginUser(UserRole.CUSTOMER, "Rohan Shah");

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        Instant fixedNow = futureDay.atTime(10, 0).atZone(IST).toInstant();
        when(clock.instant()).thenReturn(fixedNow);

        ListingResponse sellListing = createSellListing(
                provider.token(), "Pav Bhaji", 5, 75, "45 Linking Road", futureDay, 10, 12, 15, 16);
        ListingResponse donateListing = createDonateListing(
                provider.token(), "Donate Rice", 10, futureDay, 10, 15, 16);

        // Cannot reserve on a DONATE listing.
        mockMvc.perform(post("/customer/orders")
                        .header("Authorization", "Bearer " + customer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCustomerOrderRequest(donateListing.id(), 1))))
                .andExpect(status().isConflict());

        // Customer reserves 2 of 5 servings -> 201 with pickupCode and pickupAddress.
        String orderJson = mockMvc.perform(post("/customer/orders")
                        .header("Authorization", "Bearer " + customer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCustomerOrderRequest(sellListing.id(), 2))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.listingId").value(sellListing.id()))
                .andExpect(jsonPath("$.foodName").value("Pav Bhaji"))
                .andExpect(jsonPath("$.restaurantName").value("Marine Cafe"))
                .andExpect(jsonPath("$.servings").value(2))
                .andExpect(jsonPath("$.totalPriceInr").value(150))
                .andExpect(jsonPath("$.status").value("RESERVED"))
                .andExpect(jsonPath("$.pickupAddress").value("45 Linking Road"))
                .andExpect(jsonPath("$.pickedUpAt").doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString();
        CustomerOrderResponse order = objectMapper.readValue(orderJson, CustomerOrderResponse.class);
        assertTrue(order.pickupCode().matches("^[2-9A-HJ-NP-Z]{6}$"));
        assertNull(order.pickedUpAt());

        // remainingServings drops from 5 to 3.
        ListingResponse afterReserve = fetchProviderListings(provider.token())[1];
        assertEquals(sellListing.id(), afterReserve.id());
        assertEquals(3, afterReserve.remainingServings());

        // Provider verifies pickup code (trimmed/case-normalized) -> PICKED_UP, listing stays OPEN (3 remaining).
        Instant pickupTime = futureDay.atTime(10, 30).atZone(IST).toInstant();
        when(clock.instant()).thenReturn(pickupTime);
        String verifiedJson = mockMvc.perform(post("/provider/listings/{listingId}/orders/verify-pickup", sellListing.id())
                        .header("Authorization", "Bearer " + provider.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pickupCode": " %s "}
                                """.formatted(order.pickupCode().toLowerCase())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(order.orderId()))
                .andExpect(jsonPath("$.status").value("PICKED_UP"))
                .andExpect(jsonPath("$.pickedUpAt").isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();
        CustomerOrderResponse verified = objectMapper.readValue(verifiedJson, CustomerOrderResponse.class);
        assertEquals(pickupTime, verified.pickedUpAt());
        assertEquals(ListingStatus.OPEN, fetchProviderListings(provider.token())[1].status());

        // Reusing the same pickupCode fails with 409 Conflict.
        mockMvc.perform(post("/provider/listings/{listingId}/orders/verify-pickup", sellListing.id())
                        .header("Authorization", "Bearer " + provider.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pickupCode": "%s"}
                                """.formatted(order.pickupCode())))
                .andExpect(status().isConflict());

        // Reserving after sellUntil fails with 409 Conflict.
        when(clock.instant()).thenReturn(futureDay.atTime(12, 5).atZone(IST).toInstant());
        mockMvc.perform(post("/customer/orders")
                        .header("Authorization", "Bearer " + customer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCustomerOrderRequest(sellListing.id(), 1))))
                .andExpect(status().isConflict());
    }

    @Test
    void autoCompletesListingWhenLastServingsReservedAndAllOrdersPickedUp() throws Exception {
        var provider = createAndLoginUser(UserRole.PROVIDER, "Zero Waste Bakery");
        var customerA = createAndLoginUser(UserRole.CUSTOMER, "Customer A");
        var customerB = createAndLoginUser(UserRole.CUSTOMER, "Customer B");

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        when(clock.instant()).thenReturn(futureDay.atTime(10, 0).atZone(IST).toInstant());

        ListingResponse listing = createSellListing(
                provider.token(), "Sourdough Loaves", 4, 60, "12 Bandra West", futureDay, 10, 12, 16, 17);

        CustomerOrderResponse orderA = reserve(customerA.token(), listing.id(), 2);
        CustomerOrderResponse orderB = reserve(customerB.token(), listing.id(), 2);

        // Verify remainingServings is 0 while both orders remain RESERVED.
        assertEquals(0, fetchProviderListings(provider.token())[0].remainingServings());

        // Verify order A -> listing remains OPEN because order B is still RESERVED.
        mockMvc.perform(post("/provider/listings/{listingId}/orders/verify-pickup", listing.id())
                        .header("Authorization", "Bearer " + provider.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pickupCode": "%s"}
                                """.formatted(orderA.pickupCode())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PICKED_UP"));
        assertEquals(ListingStatus.OPEN, fetchProviderListings(provider.token())[0].status());

        // Even if sellUntil passes before pickupEndAt, listing stays OPEN while order B is RESERVED.
        when(clock.instant()).thenReturn(futureDay.atTime(12, 30).atZone(IST).toInstant());
        assertEquals(0, timeoutService.processSellFallbacks());
        assertEquals(ListingStatus.OPEN, fetchProviderListings(provider.token())[0].status());

        // Verify order B -> remainingServings == 0 and no RESERVED orders remain -> listing becomes COMPLETED.
        mockMvc.perform(post("/provider/listings/{listingId}/orders/verify-pickup", listing.id())
                        .header("Authorization", "Bearer " + provider.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pickupCode": "%s"}
                                """.formatted(orderB.pickupCode())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PICKED_UP"));

        assertEquals(ListingStatus.COMPLETED, fetchProviderListings(provider.token())[0].status());
    }

    @Test
    void preventsOversellingUnderConcurrentReservations() throws Exception {
        var provider = createAndLoginUser(UserRole.PROVIDER, "Popular Kitchen");
        var customerA = createAndLoginUser(UserRole.CUSTOMER, "Fast Buyer A");
        var customerB = createAndLoginUser(UserRole.CUSTOMER, "Fast Buyer B");

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        when(clock.instant()).thenReturn(futureDay.atTime(10, 0).atZone(IST).toInstant());

        ListingResponse listing = createSellListing(
                provider.token(), "Biryani Bowls", 3, 110, "99 Colaba", futureDay, 10, 12, 15, 16);

        String payload = objectMapper.writeValueAsString(new CreateCustomerOrderRequest(listing.id(), 2));
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<Integer> reserveA = () -> {
                ready.countDown();
                start.await();
                return mockMvc.perform(post("/customer/orders")
                                .header("Authorization", "Bearer " + customerA.token())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(payload))
                        .andReturn().getResponse().getStatus();
            };
            Callable<Integer> reserveB = () -> {
                ready.countDown();
                start.await();
                return mockMvc.perform(post("/customer/orders")
                                .header("Authorization", "Bearer " + customerB.token())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(payload))
                        .andReturn().getResponse().getStatus();
            };

            Future<Integer> futureA = executor.submit(reserveA);
            Future<Integer> futureB = executor.submit(reserveB);
            ready.await();
            start.countDown();

            int statusA = futureA.get();
            int statusB = futureB.get();
            assertEquals(List.of(201, 409), List.of(statusA, statusB).stream().sorted().toList());
        }

        ListingResponse afterRace = fetchProviderListings(provider.token())[0];
        assertEquals(1, afterRace.remainingServings());

        int orderCount = jdbc.sql("SELECT count(*) FROM customer_orders WHERE listing_id = ?")
                .param(listing.id()).query(Integer.class).single();
        assertEquals(1, orderCount);
    }

    @Test
    void enforcesRoleAccessCustomerIsolationAndProviderOwnership() throws Exception {
        String adminToken = createAndLoginAdmin();
        var providerA = createAndLoginUser(UserRole.PROVIDER, "Provider A");
        var providerB = createAndLoginUser(UserRole.PROVIDER, "Provider B");
        var ngo = createNgoUser();
        var customerA = createAndLoginUser(UserRole.CUSTOMER, "Customer A");
        var customerB = createAndLoginUser(UserRole.CUSTOMER, "Customer B");

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        Instant startTime = futureDay.atTime(10, 0).atZone(IST).toInstant();
        when(clock.instant()).thenReturn(startTime);

        ListingResponse listing = createSellListing(
                providerA.token(), "Veg Thali", 10, 85, "10 MG Road", futureDay, 10, 12, 15, 16);

        // Unauthenticated requests -> 401.
        mockMvc.perform(get("/customer/orders")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/customer/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listingId\":1,\"servings\":1}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/provider/listings/{listingId}/orders/verify-pickup", listing.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pickupCode\":\"ABC234\"}"))
                .andExpect(status().isUnauthorized());

        // Non-CUSTOMER roles blocked from /customer/** -> 403.
        for (String nonCustomerToken : List.of(providerA.token(), ngo.token(), adminToken)) {
            mockMvc.perform(get("/customer/orders").header("Authorization", "Bearer " + nonCustomerToken))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/customer/orders")
                            .header("Authorization", "Bearer " + nonCustomerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateCustomerOrderRequest(listing.id(), 1))))
                    .andExpect(status().isForbidden());
        }

        // Empty customer orders -> 200 [].
        mockMvc.perform(get("/customer/orders").header("Authorization", "Bearer " + customerB.token()))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        // Customer A places two orders -> sees newest first; Customer B sees none.
        CustomerOrderResponse firstOrder = reserve(customerA.token(), listing.id(), 1);
        when(clock.instant()).thenReturn(startTime.plusSeconds(60));
        CustomerOrderResponse secondOrder = reserve(customerA.token(), listing.id(), 2);

        String customerAOrdersJson = mockMvc.perform(get("/customer/orders")
                        .header("Authorization", "Bearer " + customerA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andReturn()
                .getResponse()
                .getContentAsString();
        CustomerOrderResponse[] customerAOrders = objectMapper.readValue(customerAOrdersJson, CustomerOrderResponse[].class);
        assertEquals(secondOrder.orderId(), customerAOrders[0].orderId());
        assertEquals(firstOrder.orderId(), customerAOrders[1].orderId());

        mockMvc.perform(get("/customer/orders").header("Authorization", "Bearer " + customerB.token()))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        // Provider B cannot verify pickup on Provider A's listing (403).
        mockMvc.perform(post("/provider/listings/{listingId}/orders/verify-pickup", listing.id())
                        .header("Authorization", "Bearer " + providerB.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pickupCode": "%s"}
                                """.formatted(firstOrder.pickupCode())))
                .andExpect(status().isForbidden());

        // Non-PROVIDER roles blocked from verify-pickup (403).
        for (String nonProviderToken : List.of(customerA.token(), ngo.token(), adminToken)) {
            mockMvc.perform(post("/provider/listings/{listingId}/orders/verify-pickup", listing.id())
                            .header("Authorization", "Bearer " + nonProviderToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"pickupCode": "%s"}
                                    """.formatted(firstOrder.pickupCode())))
                    .andExpect(status().isForbidden());
        }

        // Unknown pickup code or listing -> 404.
        mockMvc.perform(post("/provider/listings/{listingId}/orders/verify-pickup", listing.id())
                        .header("Authorization", "Bearer " + providerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pickupCode\":\"ZZZZZZ\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/provider/listings/{listingId}/orders/verify-pickup", 999999L)
                        .header("Authorization", "Bearer " + providerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pickupCode\":\"ZZZZZZ\"}"))
                .andExpect(status().isNotFound());
        assertNotNull(CustomerOrderStatus.RESERVED);
    }

    @Test
    void cancellationRequiresOwnershipAndRestoresStockExactlyOnceBeforeSaleEnds() throws Exception {
        var seller = createAndLoginUser(UserRole.PROVIDER, "Cafe");
        var buyer = createAndLoginUser(UserRole.CUSTOMER, "Customer");
        var other = createAndLoginUser(UserRole.CUSTOMER, "Other");
        var day = LocalDate.now(IST).plusDays(1);
        when(clock.instant()).thenReturn(day.atTime(10,0).atZone(IST).toInstant());
        var listing = createSellListing(seller.token(), "Idli", 5, 40, "Main Road", day, 10, 12, 15, 16);
        var order = reserve(buyer.token(), listing.id(), 3);
        String path = "/customer/orders/" + order.orderId() + "/cancel";
        mockMvc.perform(post(path).header("Authorization","Bearer "+other.token())).andExpect(status().isNotFound());
        mockMvc.perform(post(path).header("Authorization","Bearer "+seller.token())).andExpect(status().isForbidden());
        mockMvc.perform(post(path).header("Authorization","Bearer "+buyer.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        mockMvc.perform(post(path).header("Authorization","Bearer "+buyer.token())).andExpect(status().isConflict());
        assertEquals(5, fetchProviderListings(seller.token())[0].remainingServings());
        var second = reserve(buyer.token(), listing.id(), 5);
        when(clock.instant()).thenReturn(day.atTime(12,0).atZone(IST).toInstant());
        mockMvc.perform(post("/customer/orders/"+second.orderId()+"/cancel")
                .header("Authorization","Bearer "+buyer.token())).andExpect(status().isConflict());
        assertEquals(0, fetchProviderListings(seller.token())[0].remainingServings());
    }

    private CustomerOrderResponse reserve(String customerToken, long listingId, int servings) throws Exception {
        String json = mockMvc.perform(post("/customer/orders")
                        .header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCustomerOrderRequest(listingId, servings))))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readValue(json, CustomerOrderResponse.class);
    }

    private ListingResponse createSellListing(
            String providerToken,
            String foodName,
            int servings,
            int priceInr,
            String address,
            LocalDate futureDay,
            int startHourIst,
            int sellUntilHourIst,
            int endHourIst,
            int safeTillHourIst) throws Exception {
        var request = new CreateListingRequest(
                foodName,
                servings,
                FoodType.VEG,
                address,
                LAT,
                LON,
                futureDay.atTime(startHourIst, 0).atZone(IST).toOffsetDateTime(),
                futureDay.atTime(endHourIst, 0).atZone(IST).toOffsetDateTime(),
                futureDay.atTime(safeTillHourIst, 0).atZone(IST).toOffsetDateTime(),
                ListingMode.SELL,
                priceInr,
                futureDay.atTime(sellUntilHourIst, 0).atZone(IST).toOffsetDateTime());
        return postListing(providerToken, request);
    }

    private ListingResponse createDonateListing(
            String providerToken,
            String foodName,
            int servings,
            LocalDate futureDay,
            int startHourIst,
            int endHourIst,
            int safeTillHourIst) throws Exception {
        var request = new CreateListingRequest(
                foodName,
                servings,
                FoodType.VEG,
                "Donate Address",
                LAT,
                LON,
                futureDay.atTime(startHourIst, 0).atZone(IST).toOffsetDateTime(),
                futureDay.atTime(endHourIst, 0).atZone(IST).toOffsetDateTime(),
                futureDay.atTime(safeTillHourIst, 0).atZone(IST).toOffsetDateTime());
        return postListing(providerToken, request);
    }

    private ListingResponse postListing(String providerToken, CreateListingRequest request) throws Exception {
        String json = mockMvc.perform(post("/listings")
                        .header("Authorization", "Bearer " + providerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readValue(json, ListingResponse.class);
    }

    private ListingResponse[] fetchProviderListings(String providerToken) throws Exception {
        String json = mockMvc.perform(get("/provider/listings")
                        .header("Authorization", "Bearer " + providerToken))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readValue(json, ListingResponse[].class);
    }

    private UserAccount createNgoUser() throws Exception {
        var ngo = createAndLoginUser(UserRole.NGO, "Sample NGO");
        var request = new SubmitNgoProfileRequest(
                "REG-" + UUID.randomUUID(),
                "Coordinator",
                "coord-" + UUID.randomUUID() + "@example.test",
                "+91-9800000010",
                "NGO Street",
                LAT,
                LON,
                10,
                50,
                "ALL",
                LocalTime.of(9, 0),
                LocalTime.of(18, 0));
        mockMvc.perform(post("/ngo/profile")
                        .header("Authorization", "Bearer " + ngo.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());
        return ngo;
    }

    private String createAndLoginAdmin() throws Exception {
        String email = "admin-ord-" + UUID.randomUUID() + "@example.test";
        var props = new AdminBootstrapProperties(true, email, "AdminPass!123", "Order Admin", null);
        new AdminBootstrapRunner(props, userRepository, passwordEncoder).bootstrapIfEnabled();
        createdUserIds.add(userRepository.findByEmail(email).orElseThrow().id());
        return loginAndExtractToken(email, "AdminPass!123");
    }

    private UserAccount createAndLoginUser(UserRole role, String displayName) throws Exception {
        String email = role.name().toLowerCase() + "-ord-" + UUID.randomUUID() + "@example.test";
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
                .andReturn()
                .getResponse()
                .getContentAsString();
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
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(json).get("accessToken").asString();
    }

    private record UserAccount(long userId, String token) {
    }
}
