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
import com.foodsurplus.listing.ListingResponse;
import com.foodsurplus.matching.DonationMatchingService;
import com.foodsurplus.ngo.SubmitNgoProfileRequest;
import com.foodsurplus.offer.NgoOfferResponse;
import com.foodsurplus.offer.OfferStatus;
import com.foodsurplus.security.AdminBootstrapProperties;
import com.foodsurplus.security.AdminBootstrapRunner;
import com.foodsurplus.user.UserRepository;
import com.foodsurplus.user.UserRole;

import static org.hamcrest.Matchers.nullValue;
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
class DonationMatchingIntegrationTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final double LISTING_LAT = 19.0760;
    private static final double LISTING_LON = 72.8777;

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
    private DonationMatchingService matchingService;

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
        jdbc.sql("DELETE FROM listings WHERE provider_id = ANY(?)").param(ids).update();
        jdbc.sql("DELETE FROM ngo_profiles WHERE user_id = ANY(?)").param(ids).update();
        jdbc.sql("DELETE FROM users WHERE id = ANY(?)").param(ids).update();
        createdUserIds.clear();
    }

    @Test
    void dispatchesNearestApprovedNgoEnforcesOfferPrivacyAndSupportsCascadeReuse() throws Exception {
        String adminToken = createAndLoginAdmin();
        String providerToken = createAndLoginUser(UserRole.PROVIDER, "Provider One");

        // Security checks on GET /ngo/offers.
        mockMvc.perform(get("/ngo/offers")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/ngo/offers").header("Authorization", "Bearer " + providerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/ngo/offers").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isForbidden());

        // NGO A (~0.5 km away) and NGO B (~4.4 km away), both APPROVED and eligible.
        var ngoA = createApprovedNgo(adminToken, 19.0800, 72.8800, 100, "VEG", LocalTime.of(9, 0), LocalTime.of(18, 0));
        var ngoB = createApprovedNgo(adminToken, 19.1100, 72.9000, 100, "ALL", LocalTime.of(9, 0), LocalTime.of(18, 0));

        ListingResponse firstListing = createListing(providerToken, "Paneer Curry", FoodType.VEG, 30, 10, 14);
        ListingResponse secondListing = createListing(providerToken, "Veg Pulao", FoodType.VEG, 20, 11, 15);

        // NGO B receives nothing because NGO A is nearer for both listings.
        mockMvc.perform(get("/ngo/offers")
                        .header("Authorization", "Bearer " + ngoB.token()))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        // NGO A sees both offers newest first, with pickupAddress hidden while PENDING.
        double expectedDistanceKm = GeoDistance.haversineKm(LISTING_LAT, LISTING_LON, 19.0800, 72.8800);
        String offersJson = mockMvc.perform(get("/ngo/offers")
                        .header("Authorization", "Bearer " + ngoA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].listingId").value(secondListing.id()))
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[0].foodName").value("Veg Pulao"))
                .andExpect(jsonPath("$[0].foodType").value("VEG"))
                .andExpect(jsonPath("$[0].servings").value(20))
                .andExpect(jsonPath("$[0].pickupAddress").value(nullValue()))
                .andExpect(jsonPath("$[1].listingId").value(firstListing.id()))
                .andExpect(jsonPath("$[1].pickupAddress").value(nullValue()))
                .andReturn()
                .getResponse()
                .getContentAsString();
        NgoOfferResponse[] offers = objectMapper.readValue(offersJson, NgoOfferResponse[].class);
        assertEquals(expectedDistanceKm, offers[0].distanceKm(), 0.0001);
        assertNull(offers[0].pickupAddress());

        // Simulating decline on firstListing: cascade dispatch skips NGO A and offers to NGO B.
        long firstOfferId = offers[1].offerId();
        jdbc.sql("UPDATE donation_offers SET status = 'DECLINED', responded_at = now() WHERE id = ?")
                .param(firstOfferId)
                .update();
        var cascadedOffer = matchingService.dispatchNextOffer(firstListing.id()).orElseThrow();
        assertEquals(ngoB.userId(), cascadedOffer.ngoId());
        assertEquals(OfferStatus.PENDING, cascadedOffer.status());

        // When an offer is ACCEPTED, pickupAddress becomes visible to that NGO.
        jdbc.sql("""
                UPDATE donation_offers
                SET status = 'ACCEPTED',
                    responded_at = now(),
                    agreed_pickup_start_at = ?,
                    agreed_pickup_end_at = ?
                WHERE id = ?
                """)
                .params(
                        OffsetDateTime.ofInstant(firstListing.pickupStartAt(), java.time.ZoneOffset.UTC),
                        OffsetDateTime.ofInstant(firstListing.pickupEndAt(), java.time.ZoneOffset.UTC),
                        cascadedOffer.id())
                .update();

        mockMvc.perform(get("/ngo/offers")
                        .header("Authorization", "Bearer " + ngoB.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("ACCEPTED"))
                .andExpect(jsonPath("$[0].pickupAddress").value("100 Marine Drive"));
    }

    @Test
    void filtersIneligibleNgosAndLeavesListingOpenWhenNoneMatch() throws Exception {
        String adminToken = createAndLoginAdmin();
        String providerToken = createAndLoginUser(UserRole.PROVIDER, "Filter Provider");

        // Closer ineligible NGOs at or near the listing location:
        // 1. PENDING verification status
        createNgoProfile(19.0760, 72.8777, 100, "ALL", LocalTime.of(9, 0), LocalTime.of(18, 0));
        // 2. REJECTED verification status
        var rejectedNgo = createNgoProfile(19.0760, 72.8777, 100, "ALL", LocalTime.of(9, 0), LocalTime.of(18, 0));
        reviewNgo(adminToken, rejectedNgo.userId(), "REJECTED");
        // 3. Insufficient capacity (max_servings_per_donation = 24 < 25)
        createApprovedNgo(adminToken, 19.0765, 72.8780, 24, "ALL", LocalTime.of(9, 0), LocalTime.of(18, 0));
        // 4. Incompatible food type (VEG only for NON_VEG listing)
        createApprovedNgo(adminToken, 19.0770, 72.8785, 100, "VEG", LocalTime.of(9, 0), LocalTime.of(18, 0));
        // 5. Non-overlapping pickup window (14:00..18:00 touches listing 10:00..14:00 with zero positive overlap)
        createApprovedNgo(adminToken, 19.0775, 72.8790, 100, "ALL", LocalTime.of(14, 0), LocalTime.of(18, 0));
        // 6. Outside 15 km default radius (~24.9 km north)
        createApprovedNgo(adminToken, 19.3000, 72.8777, 100, "ALL", LocalTime.of(9, 0), LocalTime.of(18, 0));

        // No eligible NGO exists: listing still succeeds (201, OPEN) with 0 offers created.
        ListingResponse unmatchable = createListing(providerToken, "Chicken Biryani", FoodType.NON_VEG, 25, 10, 14);
        int offerCount = jdbc.sql("SELECT count(*) FROM donation_offers WHERE listing_id = ?")
                .param(unmatchable.id())
                .query(Integer.class)
                .single();
        assertEquals(0, offerCount);

        // Add one farther eligible APPROVED NGO (~8.4 km away, 1h overlap 13:00..14:00 IST, accepts ALL, capacity 30).
        var eligibleNgo = createApprovedNgo(adminToken, 19.1400, 72.9200, 30, "ALL", LocalTime.of(13, 0), LocalTime.of(17, 0));

        ListingResponse matchedListing = createListing(providerToken, "Mutton Curry", FoodType.NON_VEG, 25, 10, 14);
        mockMvc.perform(get("/ngo/offers")
                        .header("Authorization", "Bearer " + eligibleNgo.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].listingId").value(matchedListing.id()))
                .andExpect(jsonPath("$[0].status").value("PENDING"));
    }

    @Test
    void capsOfferDeadlineAtPickupEndAtWhenSoonerThanOfferTtl() throws Exception {
        String adminToken = createAndLoginAdmin();
        String providerToken = createAndLoginUser(UserRole.PROVIDER, "Expiry Provider");
        var ngo = createApprovedNgo(adminToken, 19.0800, 72.8800, 100, "ALL", LocalTime.of(8, 0), LocalTime.of(20, 0));

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        Instant fixedNow = futureDay.atTime(10, 0).atZone(IST).toInstant();
        when(clock.instant()).thenReturn(fixedNow);

        // pickupEndAt is 5 minutes after fixedNow (< 15 min TTL) -> expiresAt must be capped at pickupEndAt.
        OffsetDateTime shortStart = futureDay.atTime(9, 30).atZone(IST).toOffsetDateTime();
        OffsetDateTime shortEnd = futureDay.atTime(10, 5).atZone(IST).toOffsetDateTime();
        OffsetDateTime shortSafeTill = futureDay.atTime(11, 0).atZone(IST).toOffsetDateTime();
        ListingResponse shortListing = createListing(providerToken, "Short Window Meals", FoodType.VEG, 15, shortStart, shortEnd, shortSafeTill);

        // pickupEndAt is 2 hours after fixedNow (> 15 min TTL) -> expiresAt must equal fixedNow + 15 minutes.
        OffsetDateTime longStart = futureDay.atTime(10, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime longEnd = futureDay.atTime(12, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime longSafeTill = futureDay.atTime(13, 0).atZone(IST).toOffsetDateTime();
        ListingResponse longListing = createListing(providerToken, "Normal Window Meals", FoodType.VEG, 15, longStart, longEnd, longSafeTill);

        String offersJson = mockMvc.perform(get("/ngo/offers")
                        .header("Authorization", "Bearer " + ngo.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andReturn()
                .getResponse()
                .getContentAsString();
        NgoOfferResponse[] offers = objectMapper.readValue(offersJson, NgoOfferResponse[].class);

        NgoOfferResponse longOffer = offers[0];
        NgoOfferResponse shortOffer = offers[1];
        assertEquals(longListing.id(), longOffer.listingId());
        assertEquals(fixedNow.plusSeconds(15 * 60L), longOffer.expiresAt());

        assertEquals(shortListing.id(), shortOffer.listingId());
        assertEquals(shortEnd.toInstant(), shortOffer.expiresAt());
        assertTrue(shortOffer.expiresAt().isAfter(fixedNow));
    }

    private ListingResponse createListing(
            String providerToken,
            String foodName,
            FoodType foodType,
            int servings,
            int startHourIst,
            int endHourIst) throws Exception {
        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        OffsetDateTime start = futureDay.atTime(startHourIst, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime end = futureDay.atTime(endHourIst, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime safeTill = futureDay.atTime(endHourIst + 1, 0).atZone(IST).toOffsetDateTime();
        return createListing(providerToken, foodName, foodType, servings, start, end, safeTill);
    }

    private ListingResponse createListing(
            String providerToken,
            String foodName,
            FoodType foodType,
            int servings,
            OffsetDateTime start,
            OffsetDateTime end,
            OffsetDateTime safeTill) throws Exception {
        var request = new CreateListingRequest(
                foodName,
                servings,
                foodType,
                "100 Marine Drive",
                LISTING_LAT,
                LISTING_LON,
                start,
                end,
                safeTill);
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

    private NgoAccount createApprovedNgo(
            String adminToken,
            double latitude,
            double longitude,
            int maxServings,
            String acceptedFoodType,
            LocalTime pickupStart,
            LocalTime pickupEnd) throws Exception {
        NgoAccount account = createNgoProfile(latitude, longitude, maxServings, acceptedFoodType, pickupStart, pickupEnd);
        reviewNgo(adminToken, account.userId(), "APPROVED");
        return account;
    }

    private NgoAccount createNgoProfile(
            double latitude,
            double longitude,
            int maxServings,
            String acceptedFoodType,
            LocalTime pickupStart,
            LocalTime pickupEnd) throws Exception {
        String email = "ngo-match-" + UUID.randomUUID() + "@example.test";
        long userId = registerUser(email, "NgoPass!123", "Match NGO", UserRole.NGO);
        String token = loginAndExtractToken(email, "NgoPass!123");
        var request = new SubmitNgoProfileRequest(
                "REG-" + UUID.randomUUID(),
                "Coordinator",
                "coord-" + UUID.randomUUID() + "@example.test",
                "+91-9800000000",
                "NGO Address",
                latitude,
                longitude,
                10,
                maxServings,
                acceptedFoodType,
                pickupStart,
                pickupEnd);
        mockMvc.perform(post("/ngo/profile")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());
        return new NgoAccount(userId, token);
    }

    private void reviewNgo(String adminToken, long ngoUserId, String status) throws Exception {
        mockMvc.perform(patch("/admin/ngos/{id}/verification", ngoUserId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "%s"}
                                """.formatted(status)))
                .andExpect(status().isOk());
    }

    private String createAndLoginAdmin() throws Exception {
        String email = "admin-match-" + UUID.randomUUID() + "@example.test";
        var props = new AdminBootstrapProperties(true, email, "AdminPass!123", "Matching Admin", null);
        new AdminBootstrapRunner(props, userRepository, passwordEncoder).bootstrapIfEnabled();
        createdUserIds.add(userRepository.findByEmail(email).orElseThrow().id());
        return loginAndExtractToken(email, "AdminPass!123");
    }

    private String createAndLoginUser(UserRole role, String displayName) throws Exception {
        String email = role.name().toLowerCase() + "-" + UUID.randomUUID() + "@example.test";
        registerUser(email, "UserPass!123", displayName, role);
        return loginAndExtractToken(email, "UserPass!123");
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

    private record NgoAccount(long userId, String token) {
    }
}
