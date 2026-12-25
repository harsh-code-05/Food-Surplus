package com.foodsurplus.listing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.foodsurplus.common.ApiException;
import com.foodsurplus.common.GeoCoordinates;
import com.foodsurplus.matching.DonationMatchingService;
import com.foodsurplus.matching.MatchingProperties;
import com.foodsurplus.offer.DonationOfferRecord;
import com.foodsurplus.offer.DonationOfferRepository;
import com.foodsurplus.offer.OfferStatus;

/**
 * Coordinates DONATE and SELL listing creation, nearby customer discovery, completion, and provider queries.
 */
@Service
public class ListingService {

    private static final double MAX_NEARBY_RADIUS_KM = 50.0;

    private final ListingRepository repository;
    private final DonationOfferRepository offerRepository;
    private final DonationMatchingService matchingService;
    private final MatchingProperties matchingProperties;
    private final Clock clock;

    public ListingService(
            ListingRepository repository,
            DonationOfferRepository offerRepository,
            DonationMatchingService matchingService,
            MatchingProperties matchingProperties,
            Clock clock) {
        this.repository = repository;
        this.offerRepository = offerRepository;
        this.matchingService = matchingService;
        this.matchingProperties = matchingProperties;
        this.clock = clock;
    }

    public List<DonationMatchingService.Choice> nearby(CreateListingRequest request) {
        return matchingService.nearby(request);
    }

    @Transactional
    public ListingResponse createListing(long providerId, CreateListingRequest request) {
        Instant now = clock.instant();
        if (request.preparedAt() != null && (request.preparedAt().toInstant().isAfter(now)
                || request.preparedAt().toInstant().isAfter(request.pickupStartAt().toInstant()))) {
            throw ApiException.badRequest("Preparation must be in the past and no later than pickup start");
        }
        if (!request.pickupEndAt().toInstant().isAfter(now)) {
            throw ApiException.badRequest("pickupEndAt must be in the future");
        }
        if (request.mode() == ListingMode.SELL && !request.sellUntil().toInstant().isAfter(now)) {
            throw ApiException.badRequest("sellUntil must be in the future");
        }

        ListingResponse created = repository.insert(providerId, request);
        if (created.mode() == ListingMode.DONATE) {
            var offer = matchingService.dispatchNextOffer(created, request.preferredNgoId());
            if (request.preferredNgoId() != null && offer.isEmpty()) {
                throw ApiException.conflict("Selected NGO is unavailable. Refresh nearby NGOs or choose automatic matching.");
            }
        }
        return created;
    }

    @Transactional(readOnly = true)
    public List<ListingResponse> listOwnListings(long providerId) {
        return repository.findByProviderId(providerId);
    }

    @Transactional(readOnly = true)
    public List<NearbyListingResponse> findNearbySellListings(Double lat, Double lng, Double radiusKm) {
        if (lat == null || !GeoCoordinates.isValidLatitude(lat)) {
            throw ApiException.badRequest("lat must be between -90 and 90");
        }
        if (lng == null || !GeoCoordinates.isValidLongitude(lng)) {
            throw ApiException.badRequest("lng must be between -180 and 180");
        }
        double effectiveRadius = radiusKm == null ? matchingProperties.defaultRadiusKm() : radiusKm;
        if (!Double.isFinite(effectiveRadius) || effectiveRadius <= 0.0 || effectiveRadius > MAX_NEARBY_RADIUS_KM) {
            throw ApiException.badRequest("radiusKm must be > 0 and <= 50");
        }

        OffsetDateTime now = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        return repository.findNearbyOpenSellListings(now, lat, lng, effectiveRadius);
    }

    @Transactional
    public ListingResponse completeListing(long listingId, long providerId, String submittedPickupCode) {
        ListingResponse listing = repository.findByIdForUpdate(listingId)
                .orElseThrow(() -> ApiException.notFound("Listing not found"));

        if (!listing.providerId().equals(providerId)) {
            throw ApiException.forbidden("You do not own this listing");
        }
        if (listing.mode() != ListingMode.DONATE) {
            throw ApiException.conflict("Only DONATE listings can be verified for NGO collection");
        }

        DonationOfferRecord offer = offerRepository.findLatestOfferForListingForUpdate(listingId)
                .orElseThrow(() -> ApiException.conflict(
                        listing.status() != ListingStatus.OPEN
                                ? "Listing is not OPEN"
                                : "Listing cannot be completed without an ACCEPTED offer"));

        if (offer.status() == OfferStatus.COLLECTED) {
            throw ApiException.conflict("Donation offer has already been collected");
        }
        if (offer.status() != OfferStatus.ACCEPTED) {
            throw ApiException.conflict("Listing cannot be completed without an ACCEPTED offer");
        }
        if (listing.status() != ListingStatus.OPEN) {
            throw ApiException.conflict("Listing is not OPEN");
        }

        if (offer.pickupCode() == null || !MessageDigest.isEqual(
                offer.pickupCode().getBytes(StandardCharsets.UTF_8),
                submittedPickupCode.getBytes(StandardCharsets.UTF_8))) {
            throw ApiException.badRequest("Invalid pickup code");
        }

        if (!clock.instant().isBefore(listing.pickupEndAt())) {
            throw ApiException.conflict("Pickup window has ended");
        }
        OffsetDateTime collectedAt = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        if (offerRepository.markCollected(offer.id(), collectedAt) != 1) {
            throw ApiException.conflict("Offer is no longer ACCEPTED");
        }
        repository.completeIfFulfilled(listingId);
        return repository.findById(listingId)
                .orElseThrow(() -> ApiException.notFound("Listing not found"));
    }
}
