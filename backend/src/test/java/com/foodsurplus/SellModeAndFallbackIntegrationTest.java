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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.foodsurplus.order.CreateCustomerOrderRequest;
import com.foodsurplus.order.CustomerOrderResponse;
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

import com.foodsurplus.common.GeoDistance;
import com.foodsurplus.listing.CreateListingRequest;
import com.foodsurplus.listing.FoodType;
import com.foodsurplus.listing.ListingMode;
import com.foodsurplus.listing.ListingResponse;
import com.foodsurplus.listing.ListingStatus;
import com.foodsurplus.listing.NearbyListingResponse;
import com.foodsurplus.ngo.SubmitNgoProfileRequest;
import com.foodsurplus.offer.DonationOfferTimeoutService;
import com.foodsurplus.offer.NgoOfferResponse;
import com.foodsurplus.offer.OfferStatus;
import com.foodsurplus.security.AdminBootstrapProperties;
import com.foodsurplus.security.AdminBootstrapRunner;
import com.foodsurplus.user.UserRepository;
import com.foodsurplus.user.UserRole;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = "app.scheduler.enabled=false")
@AutoConfigureMockMvc
class SellModeAndFallbackIntegrationTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final double USER_LAT = 19.0760;
    private static final double USER_LON = 72.8777;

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
                DELETE FROM donation_offers
                WHERE ngo_id = ANY(?)
                   OR listing_id IN (SELECT id FROM listings WHERE provider_id = ANY(?))
                """).params(ids, ids).update();
        jdbc.sql("DELETE FROM customer_orders WHERE customer_id = ANY(?)").param(ids).update();
        jdbc.sql("DELETE FROM listings WHERE provider_id = ANY(?)").param(ids).update();
        jdbc.sql("DELETE FROM ngo_profiles WHERE user_id = ANY(?)").param(ids).update();
        jdbc.sql("DELETE FROM users WHERE id = ANY(?)").param(ids).update();
        createdUserIds.clear();
    }

    @Test
    void supportsCustomerSignupAndSellListingValidationWithoutNgoDispatch() throws Exception {
        String adminToken = createAndLoginAdmin();
        var customer = createAndLoginUser(UserRole.CUSTOMER, "Hungry Customer");
        var provider = createAndLoginUser(UserRole.PROVIDER, "Spice Kitchen");
        createApprovedNgo(adminToken, 19.0800, 72.8800, 100, LocalTime.of(9, 0), LocalTime.of(20, 0));

        // CUSTOMER cannot access provider, NGO, or admin endpoints.
        mockMvc.perform(get("/provider/listings").header("Authorization", "Bearer " + customer.token()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/ngo/offers").header("Authorization", "Bearer " + customer.token()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/ngos").header("Authorization", "Bearer " + customer.token()))
                .andExpect(status().isForbidden());

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        Instant fixedNow = futureDay.atTime(10, 0).atZone(IST).toInstant();
        when(clock.instant()).thenReturn(fixedNow);

        OffsetDateTime start = futureDay.atTime(10, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime sellUntil = futureDay.atTime(12, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime end = futureDay.atTime(14, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime safeTill = futureDay.atTime(15, 0).atZone(IST).toOffsetDateTime();

        var validSell = new CreateListingRequest(
                "Masala Dosa Box", 20, FoodType.VEG, "10 Churchgate",
                USER_LAT, USER_LON, start, end, safeTill,
                ListingMode.SELL, 80, sellUntil);
        String createdJson = mockMvc.perform(post("/listings")
                        .header("Authorization", "Bearer " + provider.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validSell)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mode").value("SELL"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.discountedPriceInr").value(80))
                .andExpect(jsonPath("$.remainingServings").value(20))
                .andReturn()
                .getResponse()
                .getContentAsString();
        ListingResponse created = objectMapper.readValue(createdJson, ListingResponse.class);
        assertEquals(sellUntil.toInstant(), created.sellUntil());

        // No NGO offer is created for a SELL listing.
        int offerCount = jdbc.sql("SELECT count(*) FROM donation_offers WHERE listing_id = ?")
                .param(created.id()).query(Integer.class).single();
        assertEquals(0, offerCount);

        // Invalid SELL requests -> 400 Bad Request:
        // sellUntil <= pickupStartAt
        assertBadRequest(provider.token(), new CreateListingRequest(
                "Item", 10, FoodType.VEG, "Addr", USER_LAT, USER_LON, start, end, safeTill,
                ListingMode.SELL, 50, start));
        // sellUntil > pickupEndAt
        assertBadRequest(provider.token(), new CreateListingRequest(
                "Item", 10, FoodType.VEG, "Addr", USER_LAT, USER_LON, start, end, safeTill,
                ListingMode.SELL, 50, end.plusMinutes(1)));
        // sellUntil <= now
        assertBadRequest(provider.token(), new CreateListingRequest(
                "Item", 10, FoodType.VEG, "Addr", USER_LAT, USER_LON, start.minusHours(1), end, safeTill,
                ListingMode.SELL, 50, start.minusMinutes(1)));
        // Non-positive price or missing price/sellUntil
        assertBadRequest(provider.token(), new CreateListingRequest(
                "Item", 10, FoodType.VEG, "Addr", USER_LAT, USER_LON, start, end, safeTill,
                ListingMode.SELL, 0, sellUntil));
        assertBadRequest(provider.token(), new CreateListingRequest(
                "Item", 10, FoodType.VEG, "Addr", USER_LAT, USER_LON, start, end, safeTill,
                ListingMode.SELL, -20, sellUntil));
        assertBadRequest(provider.token(), new CreateListingRequest(
                "Item", 10, FoodType.VEG, "Addr", USER_LAT, USER_LON, start, end, safeTill,
                ListingMode.SELL, null, sellUntil));
        assertBadRequest(provider.token(), new CreateListingRequest(
                "Item", 10, FoodType.VEG, "Addr", USER_LAT, USER_LON, start, end, safeTill,
                ListingMode.SELL, 50, null));
        // DONATE listing rejecting SELL-only fields
        assertBadRequest(provider.token(), new CreateListingRequest(
                "Item", 10, FoodType.VEG, "Addr", USER_LAT, USER_LON, start, end, safeTill,
                ListingMode.DONATE, 50, null));
        assertBadRequest(provider.token(), new CreateListingRequest(
                "Item", 10, FoodType.VEG, "Addr", USER_LAT, USER_LON, start, end, safeTill,
                ListingMode.DONATE, null, sellUntil));
    }

    @Test
    void searchesNearbyOpenSellListingsSortedNearestFirst() throws Exception {
        var customer = createAndLoginUser(UserRole.CUSTOMER, "Nearby Customer");
        var cafeNear = createAndLoginUser(UserRole.PROVIDER, "Cafe Near");
        var bistroMid = createAndLoginUser(UserRole.PROVIDER, "Bistro Mid");
        var farPlace = createAndLoginUser(UserRole.PROVIDER, "Far Bakery");

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        Instant fixedNow = futureDay.atTime(10, 0).atZone(IST).toInstant();
        when(clock.instant()).thenReturn(fixedNow);

        OffsetDateTime start = futureDay.atTime(10, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime sellUntil = futureDay.atTime(13, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime end = futureDay.atTime(15, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime safeTill = futureDay.atTime(16, 0).atZone(IST).toOffsetDateTime();

        // Near SELL (~0.5 km)
        ListingResponse nearSell = createListing(cafeNear.token(), new CreateListingRequest(
                "Idli Sambar", 12, FoodType.VEG, "Near Rd", 19.0800, 72.8800,
                start, end, safeTill, ListingMode.SELL, 60, sellUntil));
        // Mid SELL (~4.4 km)
        ListingResponse midSell = createListing(bistroMid.token(), new CreateListingRequest(
                "Chicken Wrap", 8, FoodType.NON_VEG, "Mid Rd", 19.1100, 72.9000,
                start, end, safeTill, ListingMode.SELL, 120, sellUntil));
        // Closer DONATE listing (excluded)
        createListing(cafeNear.token(), new CreateListingRequest(
                "Free Rice", 20, FoodType.VEG, "Near Rd", USER_LAT, USER_LON,
                start, end, safeTill, ListingMode.DONATE, null, null));
        // Out-of-radius SELL (~24.9 km, excluded from 15 km search)
        createListing(farPlace.token(), new CreateListingRequest(
                "Far Croissants", 10, FoodType.VEG, "Far Rd", 19.3000, 72.8777,
                start, end, safeTill, ListingMode.SELL, 90, sellUntil));

        // Parameter validation checks -> 400
        mockMvc.perform(get("/listings/nearby").param("lat", "95").param("lng", "72.8"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/listings/nearby").param("lat", "19.0").param("lng", "72.8").param("radiusKm", "55"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/listings/nearby").param("lat", "19.0").param("lng", "72.8").param("radiusKm", "0"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/listings/nearby").param("lat", "19.0"))
                .andExpect(status().isBadRequest());

        // Public browsing and CUSTOMER browsing return [nearSell, midSell] sorted nearest first.
        String nearbyJson = mockMvc.perform(get("/listings/nearby")
                        .header("Authorization", "Bearer " + customer.token())
                        .param("lat", String.valueOf(USER_LAT))
                        .param("lng", String.valueOf(USER_LON)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].listingId").value(nearSell.id()))
                .andExpect(jsonPath("$[0].restaurantName").value("Cafe Near"))
                .andExpect(jsonPath("$[0].discountedPriceInr").value(60))
                .andExpect(jsonPath("$[0].remainingServings").value(12))
                .andExpect(jsonPath("$[1].listingId").value(midSell.id()))
                .andExpect(jsonPath("$[1].restaurantName").value("Bistro Mid"))
                .andExpect(jsonPath("$[1].discountedPriceInr").value(120))
                .andExpect(jsonPath("$[1].remainingServings").value(8))
                .andReturn()
                .getResponse()
                .getContentAsString();
        NearbyListingResponse[] nearby = objectMapper.readValue(nearbyJson, NearbyListingResponse[].class);
        assertEquals(GeoDistance.haversineKm(USER_LAT, USER_LON, 19.0800, 72.8800), nearby[0].distanceKm(), 0.0001);
        assertTrue(nearby[0].distanceKm() < nearby[1].distanceKm());

        // Unauthenticated read-only browse also succeeds.
        mockMvc.perform(get("/listings/nearby")
                        .param("lat", String.valueOf(USER_LAT))
                        .param("lng", String.valueOf(USER_LON)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void keepsCustomerAndNgoPickupsIndependentAfterFallback(boolean ngoFirst) throws Exception {
        String adminToken = createAndLoginAdmin();
        var provider = createAndLoginUser(UserRole.PROVIDER, "Fallback Bakery");
        // Max capacity 20: original 25 servings wouldn't match, but 15 remaining servings will after fallback!
        var ngo = createApprovedNgo(adminToken, 19.0800, 72.8800, 20, LocalTime.of(9, 0), LocalTime.of(18, 0));

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        Instant startClock = futureDay.atTime(10, 0).atZone(IST).toInstant();
        when(clock.instant()).thenReturn(startClock);

        OffsetDateTime start = futureDay.atTime(10, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime sellUntil = futureDay.atTime(12, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime end = futureDay.atTime(14, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime safeTill = futureDay.atTime(15, 0).atZone(IST).toOffsetDateTime();

        ListingResponse sellListing = createListing(provider.token(), new CreateListingRequest(
                "Croissant Tray", 25, FoodType.VEG, "78 Baker Street", 19.0810, 72.8810,
                start, end, safeTill, ListingMode.SELL, 75, sellUntil));

        var customer = createAndLoginUser(UserRole.CUSTOMER, "Bakery Customer");
        String orderJson = mockMvc.perform(post("/customer/orders")
                        .header("Authorization", "Bearer " + customer.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCustomerOrderRequest(sellListing.id(), 10))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        var order = objectMapper.readValue(orderJson, CustomerOrderResponse.class);

        // Advance clock past sellUntil while plenty of pickup window remains (14:00 - 12:05 = 115 min >= 15 min).
        Instant fallbackTime = futureDay.atTime(12, 5).atZone(IST).toInstant();
        when(clock.instant()).thenReturn(fallbackTime);
        assertEquals(1, timeoutService.processSellFallbacks());

        // Listing disappears from GET /listings/nearby.
        mockMvc.perform(get("/listings/nearby")
                        .param("lat", String.valueOf(USER_LAT))
                        .param("lng", String.valueOf(USER_LON)))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        // Listing flipped to DONATE with servings = remaining_servings (15) and SELL fields cleared.
        String providerListJson = mockMvc.perform(get("/provider/listings")
                        .header("Authorization", "Bearer " + provider.token()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        ListingResponse converted = objectMapper.readValue(providerListJson, ListingResponse[].class)[0];
        assertEquals(ListingMode.DONATE, converted.mode());
        assertEquals(ListingStatus.OPEN, converted.status());
        assertEquals(15, converted.servings());
        assertNull(converted.discountedPriceInr());
        assertNull(converted.remainingServings());
        assertNull(converted.sellUntil());

        // Nearest eligible APPROVED NGO receives a PENDING offer.
        String offersJson = mockMvc.perform(get("/ngo/offers")
                        .header("Authorization", "Bearer " + ngo.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andReturn()
                .getResponse()
                .getContentAsString();
        NgoOfferResponse offer = objectMapper.readValue(offersJson, NgoOfferResponse[].class)[0];
        assertEquals(sellListing.id(), offer.listingId());
        assertEquals(OfferStatus.PENDING, offer.status());
        assertEquals(15, offer.servings());
        assertEquals(true, converted.hasReservedOrders());

        String acceptedJson = mockMvc.perform(post("/ngo/offers/{id}/accept", offer.offerId())
                        .header("Authorization", "Bearer " + ngo.token()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        var accepted = objectMapper.readValue(acceptedJson, NgoOfferResponse.class);
        String base = "/provider/listings/" + sellListing.id();
        for (int step = 0; step < 2; step++) {
            boolean isNgo = step == 0 ? ngoFirst : !ngoFirst;
            String path = isNgo ? "/complete" : "/orders/verify-pickup";
            String code = isNgo ? accepted.pickupCode() : order.pickupCode();
            mockMvc.perform(post(base + path)
                            .header("Authorization", "Bearer " + provider.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(java.util.Map.of("pickupCode", code))))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/provider/listings")
                            .header("Authorization", "Bearer " + provider.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].status").value(step == 0 ? "OPEN" : "COMPLETED"))
                    .andExpect(jsonPath("$[0].hasReservedOrders").value(step == 0 && ngoFirst));
        }
    }

    @Test
    void expiresSellListingWhenFallbackWindowIsTooShortOrNoServingsRemain() throws Exception {
        String adminToken = createAndLoginAdmin();
        var provider = createAndLoginUser(UserRole.PROVIDER, "Closing Kitchen");
        var ngo = createApprovedNgo(adminToken, 19.0800, 72.8800, 100, LocalTime.of(9, 0), LocalTime.of(18, 0));

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        Instant startClock = futureDay.atTime(10, 0).atZone(IST).toInstant();
        when(clock.instant()).thenReturn(startClock);

        OffsetDateTime start = futureDay.atTime(10, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime end = futureDay.atTime(14, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime safeTill = futureDay.atTime(15, 0).atZone(IST).toOffsetDateTime();

        // Case 1: sellUntil = 13:50 IST (only 10 minutes left before 14:00 pickupEndAt < 15 min minimum).
        ListingResponse shortFallback = createListing(provider.token(), new CreateListingRequest(
                "Evening Snacks", 10, FoodType.VEG, "12 Bandra", 19.0810, 72.8810,
                start, end, safeTill, ListingMode.SELL, 50,
                futureDay.atTime(13, 50).atZone(IST).toOffsetDateTime()));

        // Case 2: sellUntil = 12:00 IST with 0 remaining servings.
        ListingResponse soldOut = createListing(provider.token(), new CreateListingRequest(
                "Sold Out Thali", 10, FoodType.VEG, "12 Bandra", 19.0810, 72.8810,
                start, end, safeTill, ListingMode.SELL, 90,
                futureDay.atTime(12, 0).atZone(IST).toOffsetDateTime()));
        jdbc.sql("UPDATE listings SET remaining_servings = 0 WHERE id = ?").param(soldOut.id()).update();

        // Advance clock to 13:51 IST -> both listings expire with zero NGO offers dispatched.
        when(clock.instant()).thenReturn(futureDay.atTime(13, 51).atZone(IST).toInstant());
        assertEquals(2, timeoutService.processSellFallbacks());

        String providerListJson = mockMvc.perform(get("/provider/listings")
                        .header("Authorization", "Bearer " + provider.token()))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        ListingResponse[] listings = objectMapper.readValue(providerListJson, ListingResponse[].class);
        assertEquals(2, listings.length);
        assertEquals(ListingStatus.EXPIRED, listings[0].status());
        assertEquals(ListingStatus.EXPIRED, listings[1].status());
        assertEquals(soldOut.id(), listings[0].id());
        assertEquals(shortFallback.id(), listings[1].id());

        mockMvc.perform(get("/ngo/offers")
                        .header("Authorization", "Bearer " + ngo.token()))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }

    @Test
    void enforcesStrictRadiusIsolationBetweenKanpurAndLucknowListings() throws Exception {
        var customer = createAndLoginUser(UserRole.CUSTOMER, "Kanpur Customer");
        var kanpurKitchen = createAndLoginUser(UserRole.PROVIDER, "Kanpur Kitchen");
        var lucknowKitchen = createAndLoginUser(UserRole.PROVIDER, "Lucknow Kitchen");

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        Instant fixedNow = futureDay.atTime(10, 0).atZone(IST).toInstant();
        when(clock.instant()).thenReturn(fixedNow);

        OffsetDateTime start = futureDay.atTime(10, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime sellUntil = futureDay.atTime(13, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime end = futureDay.atTime(15, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime safeTill = futureDay.atTime(16, 0).atZone(IST).toOffsetDateTime();

        ListingResponse lucknowListing = createListing(lucknowKitchen.token(), new CreateListingRequest(
                "Lucknow Biryani", 10, FoodType.NON_VEG, "Hazratganj, Lucknow",
                26.8467, 80.9462, start, end, safeTill, ListingMode.SELL, 140, sellUntil));

        ListingResponse kanpurListing = createListing(kanpurKitchen.token(), new CreateListingRequest(
                "Kanpur Thali", 10, FoodType.VEG, "Swaroop Nagar, Kanpur",
                26.4833, 80.3167, start, end, safeTill, ListingMode.SELL, 90, sellUntil));

        double kanpurUserLat = 26.4499;
        double kanpurUserLng = 80.3319;
        double expectedKanpurDist = GeoDistance.haversineKm(kanpurUserLat, kanpurUserLng, 26.4833, 80.3167);
        double expectedLucknowDist = GeoDistance.haversineKm(kanpurUserLat, kanpurUserLng, 26.8467, 80.9462);
        assertTrue(expectedKanpurDist <= 15.0);
        assertTrue(expectedLucknowDist > 70.0);

        String nearbyJson = mockMvc.perform(get("/listings/nearby")
                        .header("Authorization", "Bearer " + customer.token())
                        .param("lat", String.valueOf(kanpurUserLat))
                        .param("lng", String.valueOf(kanpurUserLng))
                        .param("radiusKm", "15"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].listingId").value(kanpurListing.id()))
                .andExpect(jsonPath("$[0].foodName").value("Kanpur Thali"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        NearbyListingResponse[] nearby = objectMapper.readValue(nearbyJson, NearbyListingResponse[].class);
        assertEquals(expectedKanpurDist, nearby[0].distanceKm(), 0.0001);
        assertTrue(nearby[0].distanceKm() <= 15.0);

        // Tightening radius below the Kanpur kitchen distance (~4.0 km) excludes it as well.
        mockMvc.perform(get("/listings/nearby")
                        .param("lat", String.valueOf(kanpurUserLat))
                        .param("lng", String.valueOf(kanpurUserLng))
                        .param("radiusKm", "3"))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        // Expanding to max allowed 50 km still excludes the ~75 km Lucknow listing.
        mockMvc.perform(get("/listings/nearby")
                        .param("latitude", String.valueOf(kanpurUserLat))
                        .param("longitude", String.valueOf(kanpurUserLng))
                        .param("radiusKm", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].listingId").value(kanpurListing.id()));

        // Conflicting alias coordinates must fail validation with 400 Bad Request.
        mockMvc.perform(get("/listings/nearby")
                        .param("lat", String.valueOf(kanpurUserLat))
                        .param("latitude", "26.8467")
                        .param("lng", String.valueOf(kanpurUserLng))
                        .param("radiusKm", "15"))
                .andExpect(status().isBadRequest());

        assertTrue(lucknowListing.id() > 0);
    }

    @Test
    void sendsFirstOfferToSelectedEligibleNgoAndKeepsContactPrivate() throws Exception {
        String admin = createAndLoginAdmin();
        var seller = createAndLoginUser(UserRole.PROVIDER, "Bakery");
        createApprovedNgo(admin, 19.08, 72.88, 20, LocalTime.of(9, 0), LocalTime.of(18, 0));
        var chosen = createApprovedNgo(admin, 19.09, 72.88, 20, LocalTime.of(9, 0), LocalTime.of(18, 0));
        var start = LocalDate.now(IST).plusDays(2).atTime(10, 0).atZone(IST).toOffsetDateTime();
        when(clock.instant()).thenReturn(start.toInstant());
        var request = new CreateListingRequest("Rice", 5, FoodType.VEG, "Main Road", 19.08, 72.88,
                start, start.plusHours(2), start.plusHours(3), ListingMode.DONATE, null, null,
                null, start, null, chosen.userId(), null);
        mockMvc.perform(post("/provider/ngos/nearby").header("Authorization", "Bearer " + seller.token())
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[1].id").value(chosen.userId()))
                .andExpect(jsonPath("$[1].contactPhone").doesNotExist());
        var listing = createListing(seller.token(), request);
        mockMvc.perform(get("/ngo/offers").header("Authorization", "Bearer " + chosen.token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].listingId").value(listing.id()));
        var invalid = new CreateListingRequest("Rice", 51, FoodType.VEG, "Main Road", 19.08, 72.88,
                start, start.plusHours(2), start.plusHours(3), ListingMode.DONATE, null, null,
                null, start, null, chosen.userId(), null);
        mockMvc.perform(post("/listings").header("Authorization", "Bearer " + seller.token())
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/provider/listings").header("Authorization", "Bearer " + seller.token()))
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void publishesPhotoAndPriceAndHonoursDonationOptOut() throws Exception {
        var seller = createAndLoginUser(UserRole.PROVIDER, "Bakery");
        var start = LocalDate.now(IST).plusDays(2).atTime(10, 0).atZone(IST).toOffsetDateTime();
        when(clock.instant()).thenReturn(start.toInstant());
        var out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2, 2, 1), "jpeg", out);
        String photo = "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(out.toByteArray());
        var listing = createListing(seller.token(), new CreateListingRequest("Bread", 4, FoodType.VEG,
                "Main Road", 19.08, 72.88, start, start.plusHours(3), start.plusHours(4),
                ListingMode.SELL, 45, start.plusHours(1), 90, start, false, null, photo));
        assertEquals(false, listing.autoDonate());
        mockMvc.perform(get("/listings/nearby").param("lat", "19.08").param("lng", "72.88"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].originalPriceInr").value(90))
                .andExpect(jsonPath("$[0].photoData").value(photo))
                .andExpect(jsonPath("$[0].preparedAt").exists());
        assertBadRequest(seller.token(), new CreateListingRequest("Bread", 4, FoodType.VEG,
                "Main Road", 19.08, 72.88, start, start.plusHours(3), start.plusHours(4),
                ListingMode.SELL, 45, start.plusHours(1), 45, start, true, null, null));
        when(clock.instant()).thenReturn(start.plusHours(1).toInstant());
        assertEquals(1, timeoutService.processSellFallbacks());
        mockMvc.perform(get("/provider/listings").header("Authorization", "Bearer " + seller.token()))
                .andExpect(jsonPath("$[0].mode").value("SELL"))
                .andExpect(jsonPath("$[0].status").value("EXPIRED"));
    }

    private void assertBadRequest(String token, CreateListingRequest request) throws Exception {
        mockMvc.perform(post("/listings")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    private ListingResponse createListing(String token, CreateListingRequest request) throws Exception {
        String json = mockMvc.perform(post("/listings")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readValue(json, ListingResponse.class);
    }

    private UserAccount createApprovedNgo(
            String adminToken,
            double latitude,
            double longitude,
            int maxServings,
            LocalTime pickupStart,
            LocalTime pickupEnd) throws Exception {
        var ngo = createAndLoginUser(UserRole.NGO, "Sell Fallback NGO");
        var request = new SubmitNgoProfileRequest(
                "REG-" + UUID.randomUUID(),
                "NGO Coordinator",
                "coord-" + UUID.randomUUID() + "@example.test",
                "+91-9800000099",
                "NGO Rd",
                latitude,
                longitude,
                10,
                maxServings,
                "ALL",
                pickupStart,
                pickupEnd);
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
        String email = "admin-sell-" + UUID.randomUUID() + "@example.test";
        var props = new AdminBootstrapProperties(true, email, "AdminPass!123", "Sell Admin", null);
        new AdminBootstrapRunner(props, userRepository, passwordEncoder).bootstrapIfEnabled();
        createdUserIds.add(userRepository.findByEmail(email).orElseThrow().id());
        return loginAndExtractToken(email, "AdminPass!123");
    }

    private UserAccount createAndLoginUser(UserRole role, String displayName) throws Exception {
        String email = role.name().toLowerCase() + "-sell-" + UUID.randomUUID() + "@example.test";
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
