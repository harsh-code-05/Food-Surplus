package com.foodsurplus.matching;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.Locale;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.foodsurplus.common.GeoDistance;
import com.foodsurplus.listing.FoodType;
import com.foodsurplus.listing.ListingMode;
import com.foodsurplus.listing.ListingRepository;
import com.foodsurplus.listing.ListingResponse;
import com.foodsurplus.listing.ListingStatus;
import com.foodsurplus.ngo.NgoMatchCandidate;
import com.foodsurplus.ngo.NgoProfileRepository;
import com.foodsurplus.offer.DonationOfferRecord;
import com.foodsurplus.offer.DonationOfferRepository;

/**
 * Selects the nearest eligible APPROVED NGO for an OPEN DONATE listing and dispatches a PENDING offer.
 */
@Service
public class DonationMatchingService {

    private final NgoProfileRepository ngoProfileRepository;
    private final DonationOfferRepository donationOfferRepository;
    private final ListingRepository listingRepository;
    private final MatchingProperties properties;
    private final Clock clock;

    public DonationMatchingService(
            NgoProfileRepository ngoProfileRepository,
            DonationOfferRepository donationOfferRepository,
            ListingRepository listingRepository,
            MatchingProperties properties,
            Clock clock) {
        this.ngoProfileRepository = ngoProfileRepository;
        this.donationOfferRepository = donationOfferRepository;
        this.listingRepository = listingRepository;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public Optional<DonationOfferRecord> dispatchNextOffer(long listingId) {
        return listingRepository.findByIdForUpdate(listingId).flatMap(this::dispatchNextOffer);
    }

    @Transactional
    public Optional<DonationOfferRecord> dispatchNextOffer(ListingResponse listing) {
        if (listing.mode() != ListingMode.DONATE || listing.status() != ListingStatus.OPEN) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        if (!listing.pickupEndAt().isAfter(now)) {
            return Optional.empty();
        }
        if (donationOfferRepository.hasActiveOfferForListing(listing.id())) {
            return Optional.empty();
        }

        Instant ttlExpiry = now.plusSeconds(properties.offerTtlMinutes() * 60L);
        Instant expiresAt = ttlExpiry.isBefore(listing.pickupEndAt()) ? ttlExpiry : listing.pickupEndAt();
        if (!expiresAt.isAfter(now)) {
            return Optional.empty();
        }

        var topCandidate = ngoProfileRepository
                .findEligibleMatchingCandidates(listing.id(), listing.servings())
                .stream()
                .filter(candidate -> acceptsFoodType(candidate.acceptedFoodType(), listing.foodType()))
                .filter(candidate -> hasPositivePickupOverlap(listing, candidate))
                .map(candidate -> new RankedCandidate(
                        candidate.userId(),
                        GeoDistance.haversineKm(
                                listing.pickupLatitude(),
                                listing.pickupLongitude(),
                                candidate.latitude(),
                                candidate.longitude())))
                .filter(ranked -> ranked.distanceKm() <= properties.defaultRadiusKm())
                .min(Comparator.comparingDouble(RankedCandidate::distanceKm)
                        .thenComparingLong(RankedCandidate::ngoId));

        return topCandidate.map(winner -> donationOfferRepository.insertPendingOffer(
                listing.id(),
                winner.ngoId(),
                OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC)));
    }

    private static boolean acceptsFoodType(String ngoAcceptedFoodType, FoodType listingFoodType) {
        if (ngoAcceptedFoodType == null || listingFoodType == null) {
            return false;
        }
        String normalized = ngoAcceptedFoodType.trim().toUpperCase(Locale.ROOT);
        return "ALL".equals(normalized)
                || "BOTH".equals(normalized)
                || listingFoodType.name().equals(normalized);
    }

    private static boolean hasPositivePickupOverlap(ListingResponse listing, NgoMatchCandidate candidate) {
        return PickupWindowOverlap.compute(
                listing.pickupStartAt(),
                listing.pickupEndAt(),
                candidate.dailyPickupStart(),
                candidate.dailyPickupEnd()).isPresent();
    }

    private record RankedCandidate(long ngoId, double distanceKm) {
    }
}
