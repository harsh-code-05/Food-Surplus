package com.foodsurplus;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import com.foodsurplus.listing.CreateListingRequest;
import com.foodsurplus.listing.FoodType;
import com.foodsurplus.listing.ListingMode;
import com.foodsurplus.listing.ListingResponse;
import com.foodsurplus.listing.ListingStatus;
import com.foodsurplus.security.AdminBootstrapProperties;
import com.foodsurplus.security.AdminBootstrapRunner;
import com.foodsurplus.user.UserRepository;
import com.foodsurplus.user.UserRole;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@AutoConfigureMockMvc
class ProviderListingIntegrationTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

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

    private final List<Long> createdUserIds = new ArrayList<>();

    @AfterEach
    void cleanUpFixtures() {
        if (createdUserIds.isEmpty()) {
            return;
        }
        Long[] ids = createdUserIds.toArray(Long[]::new);
        jdbc.sql("""
                DELETE FROM donation_offers
                WHERE listing_id IN (SELECT id FROM listings WHERE provider_id = ANY(?))
                """).param(ids).update();
        jdbc.sql("DELETE FROM listings WHERE provider_id = ANY(?)").param(ids).update();
        jdbc.sql("DELETE FROM users WHERE id = ANY(?)").param(ids).update();
        createdUserIds.clear();
    }

    @Test
    void enforcesProviderOnlyAccessControl() throws Exception {
        String validJson = objectMapper.writeValueAsString(validRequest("Vegetable Pulao", FoodType.VEG, 25));

        mockMvc.perform(post("/listings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validJson))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/provider/listings"))
                .andExpect(status().isUnauthorized());

        String ngoEmail = "ngo-listing-" + UUID.randomUUID() + "@example.test";
        registerUser(ngoEmail, "Password!123", "NGO User", UserRole.NGO);
        String ngoToken = loginAndExtractToken(ngoEmail, "Password!123");

        mockMvc.perform(post("/listings")
                        .header("Authorization", "Bearer " + ngoToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validJson))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/provider/listings")
                        .header("Authorization", "Bearer " + ngoToken))
                .andExpect(status().isForbidden());

        String adminEmail = "admin-listing-" + UUID.randomUUID() + "@example.test";
        createBootstrappedAdmin(adminEmail, "AdminPass!123");
        String adminToken = loginAndExtractToken(adminEmail, "AdminPass!123");

        mockMvc.perform(post("/listings")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validJson))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/provider/listings")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void createsDonateListingWithServerFieldsAndIsolatesProvidersNewestFirst() throws Exception {
        String providerAEmail = "provider-a-" + UUID.randomUUID() + "@example.test";
        long providerAId = registerUser(providerAEmail, "ProviderPass!123", "Provider A", UserRole.PROVIDER);
        String providerAToken = loginAndExtractToken(providerAEmail, "ProviderPass!123");

        String providerBEmail = "provider-b-" + UUID.randomUUID() + "@example.test";
        long providerBId = registerUser(providerBEmail, "ProviderPass!123", "Provider B", UserRole.PROVIDER);
        String providerBToken = loginAndExtractToken(providerBEmail, "ProviderPass!123");

        // Empty list initially.
        mockMvc.perform(get("/provider/listings")
                        .header("Authorization", "Bearer " + providerAToken))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        // Spans UTC midnight (23:00Z -> 01:00Z) while staying within the same Asia/Kolkata calendar date (04:30 -> 06:30 IST).
        OffsetDateTime istMorningStart = futureDay.atTime(4, 30).atZone(IST).toOffsetDateTime();
        OffsetDateTime istMorningEnd = futureDay.atTime(6, 30).atZone(IST).toOffsetDateTime();
        OffsetDateTime istSafeTill = futureDay.atTime(9, 0).atZone(IST).toOffsetDateTime();

        String spoofedPayload = """
                {
                  "id": 999999,
                  "providerId": %d,
                  "status": "COMPLETED",
                  "remainingServings": 999,
                  "createdAt": "2020-01-01T00:00:00Z",
                  "foodName": "  Dal Tadka & Rice  ",
                  "servings": 40,
                  "foodType": "VEG",
                  "pickupAddress": "  42 Market Street  ",
                  "pickupLatitude": 19.0760,
                  "pickupLongitude": 72.8777,
                  "pickupStartAt": "%s",
                  "pickupEndAt": "%s",
                  "safeTill": "%s"
                }
                """.formatted(providerBId, istMorningStart, istMorningEnd, istSafeTill);

        String firstCreatedJson = mockMvc.perform(post("/listings")
                        .header("Authorization", "Bearer " + providerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(spoofedPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.providerId").value(providerAId))
                .andExpect(jsonPath("$.mode").value("DONATE"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.foodName").value("Dal Tadka & Rice"))
                .andExpect(jsonPath("$.pickupAddress").value("42 Market Street"))
                .andExpect(jsonPath("$.foodType").value("VEG"))
                .andExpect(jsonPath("$.servings").value(40))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();
        ListingResponse firstListing = objectMapper.readValue(firstCreatedJson, ListingResponse.class);
        assertNotNull(firstListing.id());
        assertEquals(ListingMode.DONATE, firstListing.mode());
        assertEquals(ListingStatus.OPEN, firstListing.status());

        // Provider A creates a second listing (NON_VEG).
        String secondCreatedJson = mockMvc.perform(post("/listings")
                        .header("Authorization", "Bearer " + providerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest("Chicken Biryani", FoodType.NON_VEG, 30))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.foodType").value("NON_VEG"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        ListingResponse secondListing = objectMapper.readValue(secondCreatedJson, ListingResponse.class);
        assertTrue(secondListing.id() > firstListing.id());

        // Provider B creates its own listing.
        String providerBCreatedJson = mockMvc.perform(post("/listings")
                        .header("Authorization", "Bearer " + providerBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequest("Bread Loaves", FoodType.VEG, 15))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.providerId").value(providerBId))
                .andReturn()
                .getResponse()
                .getContentAsString();
        ListingResponse providerBListing = objectMapper.readValue(providerBCreatedJson, ListingResponse.class);

        // Provider A sees only its own listings, newest first (created_at DESC, id DESC).
        String providerAListJson = mockMvc.perform(get("/provider/listings")
                        .header("Authorization", "Bearer " + providerAToken))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        ListingResponse[] providerAListings = objectMapper.readValue(providerAListJson, ListingResponse[].class);
        assertEquals(2, providerAListings.length);
        assertEquals(secondListing.id(), providerAListings[0].id());
        assertEquals(firstListing.id(), providerAListings[1].id());
        assertTrue(List.of(providerAListings).stream().allMatch(l -> l.providerId().equals(providerAId)));

        // Provider B sees only its own listing.
        String providerBListJson = mockMvc.perform(get("/provider/listings")
                        .header("Authorization", "Bearer " + providerBToken))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        ListingResponse[] providerBListings = objectMapper.readValue(providerBListJson, ListingResponse[].class);
        assertEquals(1, providerBListings.length);
        assertEquals(providerBListing.id(), providerBListings[0].id());
        assertEquals(providerBId, providerBListings[0].providerId());
    }

    @Test
    void rejectsInvalidListingInputsWith400() throws Exception {
        String providerEmail = "provider-invalid-" + UUID.randomUUID() + "@example.test";
        registerUser(providerEmail, "ProviderPass!123", "Validation Diner", UserRole.PROVIDER);
        String token = loginAndExtractToken(providerEmail, "ProviderPass!123");

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        OffsetDateTime start = futureDay.atTime(10, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime end = futureDay.atTime(14, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime safeTill = futureDay.atTime(16, 0).atZone(IST).toOffsetDateTime();

        // servings <= 0
        assertBadListing(token, new CreateListingRequest("Rice", 0, FoodType.VEG, "Addr", 19.0, 72.8, start, end, safeTill));
        assertBadListing(token, new CreateListingRequest("Rice", -5, FoodType.VEG, "Addr", 19.0, 72.8, start, end, safeTill));

        // Blank foodName or pickupAddress
        assertBadListing(token, new CreateListingRequest("   ", 10, FoodType.VEG, "Addr", 19.0, 72.8, start, end, safeTill));
        assertBadListing(token, new CreateListingRequest("Rice", 10, FoodType.VEG, "  ", 19.0, 72.8, start, end, safeTill));

        // Invalid coordinates
        assertBadListing(token, new CreateListingRequest("Rice", 10, FoodType.VEG, "Addr", 95.0, -190.0, start, end, safeTill));
        assertBadListing(token, new CreateListingRequest("Rice", 10, FoodType.VEG, "Addr", -91.0, 72.8, start, end, safeTill));
        assertBadListing(token, new CreateListingRequest("Rice", 10, FoodType.VEG, "Addr", 19.0, 181.0, start, end, safeTill));

        // pickupStartAt >= pickupEndAt
        assertBadListing(token, new CreateListingRequest("Rice", 10, FoodType.VEG, "Addr", 19.0, 72.8, end, end, safeTill));
        assertBadListing(token, new CreateListingRequest("Rice", 10, FoodType.VEG, "Addr", 19.0, 72.8, end, start, safeTill));

        // pickupEndAt > safeTill
        assertBadListing(token, new CreateListingRequest(
                "Rice", 10, FoodType.VEG, "Addr", 19.0, 72.8, start, end, end.minusMinutes(1)));

        // Crosses midnight in Asia/Kolkata (even though both timestamps share the same UTC date: 18:00Z and 19:00Z)
        OffsetDateTime beforeIstMidnight = futureDay.atTime(23, 30).atZone(IST).toOffsetDateTime();
        OffsetDateTime afterIstMidnight = futureDay.plusDays(1).atTime(0, 30).atZone(IST).toOffsetDateTime();
        assertBadListing(token, new CreateListingRequest(
                "Rice", 10, FoodType.VEG, "Addr", 19.0, 72.8,
                beforeIstMidnight, afterIstMidnight, afterIstMidnight.plusHours(1)));

        // Past pickupEndAt
        LocalDate pastDay = LocalDate.now(IST).minusDays(2);
        OffsetDateTime pastStart = pastDay.atTime(10, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime pastEnd = pastDay.atTime(14, 0).atZone(IST).toOffsetDateTime();
        assertBadListing(token, new CreateListingRequest(
                "Rice", 10, FoodType.VEG, "Addr", 19.0, 72.8, pastStart, pastEnd, safeTill));

        // Invalid foodType string
        String invalidFoodTypeJson = """
                {
                  "foodName": "Rice",
                  "servings": 10,
                  "foodType": "SNACK",
                  "pickupAddress": "Addr",
                  "pickupLatitude": 19.0,
                  "pickupLongitude": 72.8,
                  "pickupStartAt": "%s",
                  "pickupEndAt": "%s",
                  "safeTill": "%s"
                }
                """.formatted(start, end, safeTill);
        mockMvc.perform(post("/listings")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidFoodTypeJson))
                .andExpect(status().isBadRequest());
    }

    private void assertBadListing(String token, CreateListingRequest request) throws Exception {
        mockMvc.perform(post("/listings")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    private static CreateListingRequest validRequest(String foodName, FoodType foodType, int servings) {
        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        OffsetDateTime start = futureDay.atTime(10, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime end = futureDay.atTime(14, 0).atZone(IST).toOffsetDateTime();
        OffsetDateTime safeTill = futureDay.atTime(16, 0).atZone(IST).toOffsetDateTime();
        return new CreateListingRequest(
                foodName,
                servings,
                foodType,
                "100 Residency Road",
                19.0760,
                72.8777,
                start,
                end,
                safeTill);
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

    private void createBootstrappedAdmin(String email, String password) {
        var props = new AdminBootstrapProperties(true, email, password, "Listing Test Admin", null);
        new AdminBootstrapRunner(props, userRepository, passwordEncoder).bootstrapIfEnabled();
        createdUserIds.add(userRepository.findByEmail(email).orElseThrow().id());
    }
}
