package com.foodsurplus.listing;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.foodsurplus.common.ApiException;
import com.foodsurplus.common.GeoCoordinates;
import com.foodsurplus.common.GeoDistance;
import com.foodsurplus.matching.DonationMatchingService;
import com.foodsurplus.matching.MatchingProperties;
import com.foodsurplus.offer.DonationOfferRepository;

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

    @Transactional
    public ListingResponse createListing(long providerId, CreateListingRequest request) {
        Instant now = clock.instant();
        if (!request.pickupEndAt().toInstant().isAfter(now)) {
            throw ApiException.badRequest("pickupEndAt must be in the future");
        }
        if (request.mode() == ListingMode.SELL && !request.sellUntil().toInstant().isAfter(now)) {
            throw ApiException.badRequest("sellUntil must be in the future");
        }

        ListingResponse created = repository.insert(providerId, request);
        if (created.mode() == ListingMode.DONATE) {
            matchingService.dispatchNextOffer(created);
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
        return repository.findOpenSellListings(now).stream()
                .map(candidate -> {
                    double distanceKm = GeoDistance.haversineKm(
                            lat, lng, candidate.pickupLatitude(), candidate.pickupLongitude());
                    return new NearbyListingResponse(
                            candidate.listingId(),
                            candidate.restaurantName(),
                            candidate.foodName(),
                            candidate.foodType(),
                            candidate.discountedPriceInr(),
                            candidate.remainingServings(),
                            distanceKm,
                            candidate.pickupStartAt(),
                            candidate.pickupEndAt(),
                            candidate.sellUntil());
                })
                .filter(listing -> listing.distanceKm() <= effectiveRadius)
                .sorted(Comparator.comparingDouble(NearbyListingResponse::distanceKm)
                        .thenComparingLong(NearbyListingResponse::listingId))
                .toList();
    }

    @Transactional
    public ListingResponse completeListing(long listingId, long providerId) {
        ListingResponse listing = repository.findByIdForUpdate(listingId)
                .orElseThrow(() -> ApiException.notFound("Listing not found"));

        if (!listing.providerId().equals(providerId)) {
            throw ApiException.forbidden("You do not own this listing");
        }
        if (listing.status() != ListingStatus.OPEN) {
            throw ApiException.conflict("Listing is not OPEN");
        }
        if (!offerRepository.hasAcceptedOfferForListing(listingId)) {
            throw ApiException.conflict("Listing cannot be completed without an ACCEPTED offer");
        }

        int updated = repository.markCompleted(listingId);
        if (updated != 1) {
            throw ApiException.conflict("Listing is no longer OPEN");
        }
        return repository.findById(listingId)
                .orElseThrow(() -> ApiException.notFound("Listing not found"));
    }
}
