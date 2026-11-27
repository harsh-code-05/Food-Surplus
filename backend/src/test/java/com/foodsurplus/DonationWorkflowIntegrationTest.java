package com.foodsurplus;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
import com.foodsurplus.listing.ListingResponse;
import com.foodsurplus.listing.ListingStatus;
import com.foodsurplus.ngo.SubmitNgoProfileRequest;
import com.foodsurplus.offer.DonationOfferTimeoutService;
import com.foodsurplus.offer.NgoOfferResponse;
import com.foodsurplus.offer.OfferStatus;
import com.foodsurplus.security.AdminBootstrapProperties;
import com.foodsurplus.security.AdminBootstrapRunner;
import com.foodsurplus.user.UserRepository;
import com.foodsurplus.user.UserRole;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
        properties = "app.scheduler.enabled=false")
@AutoConfigureMockMvc
class DonationWorkflowIntegrationTest {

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
        jdbc.sql("DELETE FROM listings WHERE provider_id = ANY(?)").param(ids).update();
        jdbc.sql("DELETE FROM ngo_profiles WHERE user_id = ANY(?)").param(ids).update();
        jdbc.sql("DELETE FROM users WHERE id = ANY(?)").param(ids).update();
        createdUserIds.clear();
    }

    @Test
    void runsEndToEndInterviewDemoTimeoutCascadeAcceptHandoffAndComplete() throws Exception {
        String adminToken = createAndLoginAdmin();
        var provider = createAndLoginUser(UserRole.PROVIDER, "Grand Kitchen", "+91-9811111111");
        var ngoA = createApprovedNgo(
                adminToken, "First Aid NGO", "Asha Rao", "+91-9800000001",
                19.0800, 72.8800, LocalTime.of(9, 0), LocalTime.of(15, 0));
        var ngoB = createApprovedNgo(
                adminToken, "Hope Shelter", "Meera Nair", "+91-9822222222",
                19.1100, 72.9000, LocalTime.of(11, 0), LocalTime.of(18, 0));

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        Instant startClock = futureDay.atTime(10, 0).atZone(IST).toInstant();
        when(clock.instant()).thenReturn(startClock);

        ListingResponse createdListing = createListing(
                provider.token(), "221B Marine Drive", futureDay, 10, 16, 17);

        // NGO A (nearest) receives PENDING offer with handoff details masked.
        NgoOfferResponse[] ngoAInitialOffers = fetchNgoOffers(ngoA.token());
        assertEquals(1, ngoAInitialOffers.length);
        NgoOfferResponse offerA = ngoAInitialOffers[0];
        assertEquals(OfferStatus.PENDING, offerA.status());
        assertNull(offerA.pickupAddress());
        assertNull(offerA.agreedPickupStartAt());
        assertNull(offerA.agreedPickupEndAt());
        assertNull(offerA.providerContact());
        assertNull(offerA.pickupCode());
        assertNull(offerA.collectedAt());
        assertEquals(startClock.plusSeconds(15 * 60L), offerA.expiresAt());

        // Provider listing shows matchedNgo = null before acceptance.
        ListingResponse[] providerBeforeAccept = fetchProviderListings(provider.token());
        assertEquals(1, providerBeforeAccept.length);
        assertNull(providerBeforeAccept[0].matchedNgo());

        // Advance clock past NGO A's offer_deadline_at and run timeout scheduler logic.
        Instant afterTimeout = startClock.plusSeconds(16 * 60L);
        when(clock.instant()).thenReturn(afterTimeout);
        int expiredCount = timeoutService.processExpiredOffers();
        assertEquals(1, expiredCount);

        // NGO A's offer is EXPIRED; NGO B receives the cascaded PENDING offer.
        NgoOfferResponse[] ngoBOffers = fetchNgoOffers(ngoB.token());
        assertEquals(1, ngoBOffers.length);
        NgoOfferResponse offerB = ngoBOffers[0];
        assertEquals(OfferStatus.PENDING, offerB.status());
        assertEquals(createdListing.id(), offerB.listingId());
        assertNull(offerB.pickupAddress());

        // NGO B accepts -> exact pickupAddress, overlapping pickup window (11:00..16:00 IST), and provider contact reveal.
        Instant expectedAgreedStart = futureDay.atTime(11, 0).atZone(IST).toInstant();
        Instant expectedAgreedEnd = futureDay.atTime(16, 0).atZone(IST).toInstant();
        String acceptJson = mockMvc.perform(post("/ngo/offers/{offerId}/accept", offerB.offerId())
                        .header("Authorization", "Bearer " + ngoB.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.pickupAddress").value("221B Marine Drive"))
                .andExpect(jsonPath("$.providerContact.displayName").value("Grand Kitchen"))
                .andExpect(jsonPath("$.providerContact.email").value(provider.email()))
                .andExpect(jsonPath("$.providerContact.phone").value("+91-9811111111"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        NgoOfferResponse acceptedOfferB = objectMapper.readValue(acceptJson, NgoOfferResponse.class);
        assertEquals(expectedAgreedStart, acceptedOfferB.agreedPickupStartAt());
        assertEquals(expectedAgreedEnd, acceptedOfferB.agreedPickupEndAt());
        assertNotNull(acceptedOfferB.pickupCode());
        assertTrue(acceptedOfferB.pickupCode().matches("^[2-9A-HJ-NP-Z]{6}$"));
        assertNull(acceptedOfferB.collectedAt());

        // Provider sees NGO B's handoff details on GET /provider/listings without exposing pickupCode.
        String providerAfterAcceptRaw = mockMvc.perform(get("/provider/listings")
                        .header("Authorization", "Bearer " + provider.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].matchedNgo.pickupCode").doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertFalse(providerAfterAcceptRaw.contains(acceptedOfferB.pickupCode()));
        ListingResponse[] providerAfterAccept = objectMapper.readValue(providerAfterAcceptRaw, ListingResponse[].class);
        assertNotNull(providerAfterAccept[0].matchedNgo());
        var matchedNgo = providerAfterAccept[0].matchedNgo();
        assertEquals(ngoB.userId(), matchedNgo.ngoId());
        assertEquals("Hope Shelter", matchedNgo.organizationName());
        assertEquals("Meera Nair", matchedNgo.contactName());
        assertEquals(ngoB.contactEmail(), matchedNgo.contactEmail());
        assertEquals("+91-9822222222", matchedNgo.contactPhone());
        assertEquals(OfferStatus.ACCEPTED, matchedNgo.offerStatus());
        assertEquals(expectedAgreedStart, matchedNgo.agreedPickupStartAt());
        assertEquals(expectedAgreedEnd, matchedNgo.agreedPickupEndAt());
        assertNull(matchedNgo.collectedAt());

        // NGO A attempts a late accept -> rejected with 409 Conflict, and pickupAddress/contact/code remain masked.
        mockMvc.perform(post("/ngo/offers/{offerId}/accept", offerA.offerId())
                        .header("Authorization", "Bearer " + ngoA.token()))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/ngo/offers")
                        .header("Authorization", "Bearer " + ngoA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("EXPIRED"))
                .andExpect(jsonPath("$[0].pickupAddress").value(nullValue()))
                .andExpect(jsonPath("$[0].providerContact").value(nullValue()))
                .andExpect(jsonPath("$[0].pickupCode").value(nullValue()));

        // Wrong pickup code returns 400 and leaves offer ACCEPTED and listing OPEN.
        mockMvc.perform(post("/provider/listings/{listingId}/complete", createdListing.id())
                        .header("Authorization", "Bearer " + provider.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pickupCode": "WRONG9"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid pickup code"));
        assertEquals(OfferStatus.ACCEPTED, fetchNgoOffers(ngoB.token())[0].status());
        assertEquals(ListingStatus.OPEN, fetchProviderListings(provider.token())[0].status());

        // Provider completes collection with trimmed/lowercase valid pickupCode -> OFFER COLLECTED, LISTING COMPLETED.
        Instant collectedAt = afterTimeout.plusSeconds(300);
        when(clock.instant()).thenReturn(collectedAt);
        mockMvc.perform(post("/provider/listings/{listingId}/complete", createdListing.id())
                        .header("Authorization", "Bearer " + provider.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pickupCode": " %s "}
                                """.formatted(acceptedOfferB.pickupCode().toLowerCase(Locale.ROOT))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(createdListing.id()))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.matchedNgo.ngoId").value(ngoB.userId()))
                .andExpect(jsonPath("$.matchedNgo.offerStatus").value("COLLECTED"))
                .andExpect(jsonPath("$.matchedNgo.collectedAt").isNotEmpty())
                .andExpect(jsonPath("$.matchedNgo.pickupCode").doesNotExist());

        NgoOfferResponse collectedOfferB = fetchNgoOffers(ngoB.token())[0];
        assertEquals(OfferStatus.COLLECTED, collectedOfferB.status());
        assertEquals(acceptedOfferB.pickupCode(), collectedOfferB.pickupCode());
        assertEquals(collectedAt, collectedOfferB.collectedAt());

        // Re-verifying a COMPLETED / COLLECTED donation returns 409 Conflict.
        mockMvc.perform(post("/provider/listings/{listingId}/complete", createdListing.id())
                        .header("Authorization", "Bearer " + provider.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pickupCode": "%s"}
                                """.formatted(acceptedOfferB.pickupCode())))
                .andExpect(status().isConflict());
    }

    @Test
    void declineCascadesImmediatelyAndListingExpiresWhenPickupWindowPasses() throws Exception {
        String adminToken = createAndLoginAdmin();
        var provider = createAndLoginUser(UserRole.PROVIDER, "Cascade Kitchen", "+91-9833333333");
        var ngoA = createApprovedNgo(
                adminToken, "NGO Alpha", "Alpha Lead", "+91-9800000011",
                19.0800, 72.8800, LocalTime.of(9, 0), LocalTime.of(18, 0));
        var ngoB = createApprovedNgo(
                adminToken, "NGO Beta", "Beta Lead", "+91-9800000022",
                19.1100, 72.9000, LocalTime.of(9, 0), LocalTime.of(18, 0));

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        Instant startClock = futureDay.atTime(10, 0).atZone(IST).toInstant();
        when(clock.instant()).thenReturn(startClock);

        ListingResponse listing = createListing(provider.token(), "50 Residency Road", futureDay, 10, 14, 15);
        long offerAId = fetchNgoOffers(ngoA.token())[0].offerId();

        // NGO A declines -> NGO B immediately gets PENDING offer.
        mockMvc.perform(post("/ngo/offers/{offerId}/decline", offerAId)
                        .header("Authorization", "Bearer " + ngoA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECLINED"))
                .andExpect(jsonPath("$.pickupAddress").value(nullValue()))
                .andExpect(jsonPath("$.providerContact").value(nullValue()))
                .andExpect(jsonPath("$.pickupCode").value(nullValue()));

        NgoOfferResponse[] ngoBOffers = fetchNgoOffers(ngoB.token());
        assertEquals(1, ngoBOffers.length);
        assertEquals(OfferStatus.PENDING, ngoBOffers[0].status());
        assertEquals(listing.id(), ngoBOffers[0].listingId());

        // Advance past pickupEndAt -> timeout scheduler expires both NGO B's offer and the listing.
        when(clock.instant()).thenReturn(futureDay.atTime(14, 5).atZone(IST).toInstant());
        assertEquals(1, timeoutService.processExpiredOffers());

        assertEquals(OfferStatus.EXPIRED, fetchNgoOffers(ngoB.token())[0].status());
        assertEquals(ListingStatus.EXPIRED, fetchProviderListings(provider.token())[0].status());
    }

    @Test
    void concurrentTransitionsAreSerializedByListingRowLock() throws Exception {
        String adminToken = createAndLoginAdmin();
        var provider = createAndLoginUser(UserRole.PROVIDER, "Concurrent Diner", "+91-9844444444");
        var ngoA = createApprovedNgo(
                adminToken, "Race NGO A", "Lead A", "+91-9800000033",
                19.0800, 72.8800, LocalTime.of(9, 0), LocalTime.of(18, 0));
        var ngoB = createApprovedNgo(
                adminToken, "Race NGO B", "Lead B", "+91-9800000044",
                19.1100, 72.9000, LocalTime.of(9, 0), LocalTime.of(18, 0));

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        Instant startClock = futureDay.atTime(10, 0).atZone(IST).toInstant();
        when(clock.instant()).thenReturn(startClock);

        // Race 1: Concurrent accept vs decline on the same PENDING offer.
        ListingResponse listing1 = createListing(provider.token(), "Race Addr 1", futureDay, 10, 14, 15);
        long offer1Id = fetchNgoOffers(ngoA.token())[0].offerId();

        CountDownLatch ready1 = new CountDownLatch(2);
        CountDownLatch start1 = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<Integer> acceptTask = () -> {
                ready1.countDown();
                start1.await();
                return mockMvc.perform(post("/ngo/offers/{offerId}/accept", offer1Id)
                                .header("Authorization", "Bearer " + ngoA.token()))
                        .andReturn().getResponse().getStatus();
            };
            Callable<Integer> declineTask = () -> {
                ready1.countDown();
                start1.await();
                return mockMvc.perform(post("/ngo/offers/{offerId}/decline", offer1Id)
                                .header("Authorization", "Bearer " + ngoA.token()))
                        .andReturn().getResponse().getStatus();
            };

            Future<Integer> acceptFuture = executor.submit(acceptTask);
            Future<Integer> declineFuture = executor.submit(declineTask);
            ready1.await();
            start1.countDown();

            int acceptStatus = acceptFuture.get();
            int declineStatus = declineFuture.get();
            assertEquals(List.of(200, 409), List.of(acceptStatus, declineStatus).stream().sorted().toList());

            int activeOfferCount = jdbc.sql("""
                    SELECT count(*) FROM donation_offers
                    WHERE listing_id = ? AND status IN ('PENDING', 'ACCEPTED')
                    """).param(listing1.id()).query(Integer.class).single();
            assertEquals(1, activeOfferCount);

            if (acceptStatus == 200) {
                assertEquals(0, fetchNgoOffers(ngoB.token()).length);
                assertNotNull(fetchProviderListings(provider.token())[0].matchedNgo());
            } else {
                assertEquals(1, fetchNgoOffers(ngoB.token()).length);
                assertNull(fetchProviderListings(provider.token())[0].matchedNgo());
            }
        }
    }

    @Test
    void concurrentLateAcceptAndTimeoutCascadeAreSerializedByListingLock() throws Exception {
        String adminToken = createAndLoginAdmin();
        var provider = createAndLoginUser(UserRole.PROVIDER, "Timeout Race Diner", "+91-9844444445");
        var ngoA = createApprovedNgo(
                adminToken, "Timeout NGO A", "Lead A", "+91-9800000034",
                19.0800, 72.8800, LocalTime.of(9, 0), LocalTime.of(18, 0));
        var ngoB = createApprovedNgo(
                adminToken, "Timeout NGO B", "Lead B", "+91-9800000045",
                19.1100, 72.9000, LocalTime.of(9, 0), LocalTime.of(18, 0));

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        Instant startClock = futureDay.atTime(10, 0).atZone(IST).toInstant();
        when(clock.instant()).thenReturn(startClock);

        ListingResponse listing = createListing(provider.token(), "Race Addr 2", futureDay, 11, 16, 17);
        long offerId = fetchNgoOffers(ngoA.token())[0].offerId();
        when(clock.instant()).thenReturn(startClock.plusSeconds(20 * 60L));

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<Integer> lateAcceptTask = () -> {
                ready.countDown();
                start.await();
                return mockMvc.perform(post("/ngo/offers/{offerId}/accept", offerId)
                                .header("Authorization", "Bearer " + ngoA.token()))
                        .andReturn().getResponse().getStatus();
            };
            Callable<Integer> timeoutTask = () -> {
                ready.countDown();
                start.await();
                return timeoutService.processExpiredOffers();
            };

            Future<Integer> lateAcceptFuture = executor.submit(lateAcceptTask);
            Future<Integer> timeoutFuture = executor.submit(timeoutTask);
            ready.await();
            start.countDown();

            assertEquals(409, lateAcceptFuture.get());
            assertEquals(1, timeoutFuture.get());

            String offerStatus = jdbc.sql("SELECT status FROM donation_offers WHERE id = ?")
                    .param(offerId).query(String.class).single();
            assertEquals("EXPIRED", offerStatus);

            int ngoBPendingForListing = jdbc.sql("""
                    SELECT count(*) FROM donation_offers
                    WHERE listing_id = ? AND ngo_id = ? AND status = 'PENDING'
                    """).params(listing.id(), ngoB.userId()).query(Integer.class).single();
            assertEquals(1, ngoBPendingForListing);
        }
    }

    @Test
    void enforcesRoleOwnershipApprovalAndCompletionPreconditions() throws Exception {
        String adminToken = createAndLoginAdmin();
        var providerA = createAndLoginUser(UserRole.PROVIDER, "Provider A", "+91-9855555551");
        var providerB = createAndLoginUser(UserRole.PROVIDER, "Provider B", "+91-9855555552");
        var ngoA = createApprovedNgo(
                adminToken, "Approved NGO", "Contact A", "+91-9800000055",
                19.0800, 72.8800, LocalTime.of(9, 0), LocalTime.of(18, 0));
        var ngoB = createApprovedNgo(
                adminToken, "Other NGO", "Contact B", "+91-9800000066",
                19.1500, 72.9500, LocalTime.of(9, 0), LocalTime.of(18, 0));

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        when(clock.instant()).thenReturn(futureDay.atTime(10, 0).atZone(IST).toInstant());

        ListingResponse listing = createListing(providerA.token(), "77 Linking Road", futureDay, 10, 14, 15);
        long offerId = fetchNgoOffers(ngoA.token())[0].offerId();

        // Completing a listing without an ACCEPTED offer fails with 409.
        String sampleCodeBody = """
                {"pickupCode": "ABC234"}
                """;
        mockMvc.perform(post("/provider/listings/{listingId}/complete", listing.id())
                        .header("Authorization", "Bearer " + providerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sampleCodeBody))
                .andExpect(status().isConflict());

        // Another provider cannot complete Provider A's listing (403).
        mockMvc.perform(post("/provider/listings/{listingId}/complete", listing.id())
                        .header("Authorization", "Bearer " + providerB.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sampleCodeBody))
                .andExpect(status().isForbidden());

        // Non-provider roles cannot call complete (401/403).
        mockMvc.perform(post("/provider/listings/{listingId}/complete", listing.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sampleCodeBody))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/provider/listings/{listingId}/complete", listing.id())
                        .header("Authorization", "Bearer " + ngoA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sampleCodeBody))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/provider/listings/{listingId}/complete", listing.id())
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sampleCodeBody))
                .andExpect(status().isForbidden());

        // Non-NGO roles and unauthenticated callers cannot accept/decline (401/403).
        mockMvc.perform(post("/ngo/offers/{offerId}/accept", offerId)).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/ngo/offers/{offerId}/decline", offerId)).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/ngo/offers/{offerId}/accept", offerId)
                        .header("Authorization", "Bearer " + providerA.token()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/ngo/offers/{offerId}/decline", offerId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isForbidden());

        // Another NGO cannot accept or decline NGO A's offer (403).
        mockMvc.perform(post("/ngo/offers/{offerId}/accept", offerId)
                        .header("Authorization", "Bearer " + ngoB.token()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/ngo/offers/{offerId}/decline", offerId)
                        .header("Authorization", "Bearer " + ngoB.token()))
                .andExpect(status().isForbidden());

        // Missing offer or listing returns 404.
        mockMvc.perform(post("/ngo/offers/{offerId}/accept", 999999L)
                        .header("Authorization", "Bearer " + ngoA.token()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/provider/listings/{listingId}/complete", 999999L)
                        .header("Authorization", "Bearer " + providerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pickupCode": "ABC234"}
                                """))
                .andExpect(status().isNotFound());

        // An NGO whose verification_status is no longer APPROVED cannot accept (403).
        jdbc.sql("UPDATE ngo_profiles SET verification_status = 'REJECTED' WHERE user_id = ?")
                .param(ngoA.userId())
                .update();
        mockMvc.perform(post("/ngo/offers/{offerId}/accept", offerId)
                        .header("Authorization", "Bearer " + ngoA.token()))
                .andExpect(status().isForbidden());
    }

    @Test
    void verifiesNgoPickupCodeWithConcurrentSafetyAndRejectsInvalidOrNonAcceptedStates() throws Exception {
        String adminToken = createAndLoginAdmin();
        var provider = createAndLoginUser(UserRole.PROVIDER, "Code Guard Kitchen", "+91-9866666661");
        var ngo = createApprovedNgo(
                adminToken, "Code Guard NGO", "Guard Lead", "+91-9800000077",
                19.0800, 72.8800, LocalTime.of(9, 0), LocalTime.of(18, 0));

        LocalDate futureDay = LocalDate.now(IST).plusDays(2);
        Instant now = futureDay.atTime(10, 0).atZone(IST).toInstant();
        when(clock.instant()).thenReturn(now);

        // Declined offer cannot be completed via pickup verification (409).
        ListingResponse declinedListing = createListing(provider.token(), "11 MG Road", futureDay, 10, 14, 15);
        long declinedOfferId = fetchNgoOffers(ngo.token())[0].offerId();
        mockMvc.perform(post("/ngo/offers/{offerId}/decline", declinedOfferId)
                        .header("Authorization", "Bearer " + ngo.token()))
                .andExpect(status().isOk());
        mockMvc.perform(post("/provider/listings/{listingId}/complete", declinedListing.id())
                        .header("Authorization", "Bearer " + provider.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pickupCode": "ABC234"}
                                """))
                .andExpect(status().isConflict());

        // Accepted listing receives a 6-character code, rejects wrong/blank codes with 400, and serializes concurrent verify.
        ListingResponse activeListing = createListing(provider.token(), "22 MG Road", futureDay, 10, 14, 15);
        NgoOfferResponse[] offers = fetchNgoOffers(ngo.token());
        long offerId = List.of(offers).stream()
                .filter(o -> o.listingId().equals(activeListing.id()))
                .findFirst().orElseThrow().offerId();

        String acceptedJson = mockMvc.perform(post("/ngo/offers/{offerId}/accept", offerId)
                        .header("Authorization", "Bearer " + ngo.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pickupCode").isString())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String pickupCode = objectMapper.readValue(acceptedJson, NgoOfferResponse.class).pickupCode();
        assertNotNull(pickupCode);
        assertEquals(6, pickupCode.length());

        // Blank code fails validation (400).
        mockMvc.perform(post("/provider/listings/{listingId}/complete", activeListing.id())
                        .header("Authorization", "Bearer " + provider.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pickupCode": "   "}
                                """))
                .andExpect(status().isBadRequest());

        // Wrong code fails with 400 and keeps offer ACCEPTED.
        mockMvc.perform(post("/provider/listings/{listingId}/complete", activeListing.id())
                        .header("Authorization", "Bearer " + provider.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pickupCode": "ZZZZZZ"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid pickup code"));
        assertEquals(OfferStatus.ACCEPTED, List.of(fetchNgoOffers(ngo.token())).stream()
                .filter(o -> o.offerId().equals(offerId))
                .findFirst().orElseThrow().status());

        // Two simultaneous verification requests with the right code serialize -> [200, 409].
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<Integer> verifyTask = () -> {
                ready.countDown();
                start.await();
                return mockMvc.perform(post("/provider/listings/{listingId}/complete", activeListing.id())
                                .header("Authorization", "Bearer " + provider.token())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"pickupCode": "%s"}
                                        """.formatted(pickupCode)))
                        .andReturn().getResponse().getStatus();
            };
            Future<Integer> f1 = executor.submit(verifyTask);
            Future<Integer> f2 = executor.submit(verifyTask);
            ready.await();
            start.countDown();
            assertEquals(List.of(200, 409), List.of(f1.get(), f2.get()).stream().sorted().toList());
        }

        // Subsequent verification returns 409 Conflict.
        mockMvc.perform(post("/provider/listings/{listingId}/complete", activeListing.id())
                        .header("Authorization", "Bearer " + provider.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"pickupCode": "%s"}
                                """.formatted(pickupCode)))
                .andExpect(status().isConflict());
    }

    private ListingResponse createListing(
            String providerToken,
            String address,
            LocalDate futureDay,
            int startHourIst,
            int endHourIst,
            int safeTillHourIst) throws Exception {
        var request = new CreateListingRequest(
                "Hot Meals",
                25,
                FoodType.VEG,
                address,
                LISTING_LAT,
                LISTING_LON,
                futureDay.atTime(startHourIst, 0).atZone(IST).toOffsetDateTime(),
                futureDay.atTime(endHourIst, 0).atZone(IST).toOffsetDateTime(),
                futureDay.atTime(safeTillHourIst, 0).atZone(IST).toOffsetDateTime());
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

    private NgoOfferResponse[] fetchNgoOffers(String ngoToken) throws Exception {
        String json = mockMvc.perform(get("/ngo/offers")
                        .header("Authorization", "Bearer " + ngoToken))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readValue(json, NgoOfferResponse[].class);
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

    private NgoAccount createApprovedNgo(
            String adminToken,
            String orgName,
            String contactName,
            String contactPhone,
            double latitude,
            double longitude,
            LocalTime pickupStart,
            LocalTime pickupEnd) throws Exception {
        var user = createAndLoginUser(UserRole.NGO, orgName, contactPhone);
        String contactEmail = "contact-" + UUID.randomUUID() + "@example.test";
        var request = new SubmitNgoProfileRequest(
                "REG-" + UUID.randomUUID(),
                contactName,
                contactEmail,
                contactPhone,
                "NGO Street",
                latitude,
                longitude,
                12,
                100,
                "ALL",
                pickupStart,
                pickupEnd);
        mockMvc.perform(post("/ngo/profile")
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());
        mockMvc.perform(patch("/admin/ngos/{id}/verification", user.userId())
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "APPROVED"}
                                """))
                .andExpect(status().isOk());
        return new NgoAccount(user.userId(), user.token(), contactEmail);
    }

    private String createAndLoginAdmin() throws Exception {
        String email = "admin-wf-" + UUID.randomUUID() + "@example.test";
        var props = new AdminBootstrapProperties(true, email, "AdminPass!123", "Workflow Admin", null);
        new AdminBootstrapRunner(props, userRepository, passwordEncoder).bootstrapIfEnabled();
        createdUserIds.add(userRepository.findByEmail(email).orElseThrow().id());
        return loginAndExtractToken(email, "AdminPass!123");
    }

    private UserAccount createAndLoginUser(UserRole role, String displayName, String phone) throws Exception {
        String email = role.name().toLowerCase() + "-wf-" + UUID.randomUUID() + "@example.test";
        String json = mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "UserPass!123",
                                  "displayName": "%s",
                                  "phone": "%s",
                                  "role": "%s"
                                }
                                """.formatted(email, displayName, phone, role.name())))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        long id = objectMapper.readTree(json).get("id").asLong();
        createdUserIds.add(id);
        return new UserAccount(id, email, loginAndExtractToken(email, "UserPass!123"));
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

    private record UserAccount(long userId, String email, String token) {
    }

    private record NgoAccount(long userId, String token, String contactEmail) {
    }
}
