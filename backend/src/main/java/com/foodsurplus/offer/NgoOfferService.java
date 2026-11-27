package com.foodsurplus.offer;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.foodsurplus.common.ApiException;
import com.foodsurplus.common.PickupCodeGenerator;
import com.foodsurplus.listing.ListingRepository;
import com.foodsurplus.listing.ListingResponse;
import com.foodsurplus.listing.ListingStatus;
import com.foodsurplus.matching.DonationMatchingService;
import com.foodsurplus.matching.PickupWindowOverlap;
import com.foodsurplus.ngo.NgoProfileRepository;
import com.foodsurplus.ngo.VerificationStatus;

/**
 * Coordinates NGO offer views and concurrency-safe offer acceptance and decline transitions.
 */
@Service
public class NgoOfferService {

    private final DonationOfferRepository offerRepository;
    private final ListingRepository listingRepository;
    private final NgoProfileRepository ngoProfileRepository;
    private final DonationMatchingService matchingService;
    private final Clock clock;

    public NgoOfferService(
            DonationOfferRepository offerRepository,
            ListingRepository listingRepository,
            NgoProfileRepository ngoProfileRepository,
            DonationMatchingService matchingService,
            Clock clock) {
        this.offerRepository = offerRepository;
        this.listingRepository = listingRepository;
        this.ngoProfileRepository = ngoProfileRepository;
        this.matchingService = matchingService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<NgoOfferResponse> listOwnOffers(long ngoId) {
        return offerRepository.findOffersForNgo(ngoId);
    }

    @Transactional
    public NgoOfferResponse acceptOffer(long offerId, long ngoUserId) {
        var locked = lockListingAndVerifyOfferOwnership(offerId, ngoUserId);
        ListingResponse listing = locked.listing();
        DonationOfferRecord offer = locked.offer();

        var ngoProfile = ngoProfileRepository.findByUserId(ngoUserId)
                .filter(profile -> profile.verificationStatus() == VerificationStatus.APPROVED)
                .orElseThrow(() -> ApiException.forbidden("NGO account must be APPROVED to accept offers"));

        Instant now = clock.instant();
        if (listing.status() != ListingStatus.OPEN || !now.isBefore(listing.pickupEndAt())) {
            throw ApiException.conflict("Listing is no longer open for acceptance");
        }
        if (offer.status() != OfferStatus.PENDING) {
            throw ApiException.conflict("Offer is no longer pending");
        }
        if (!offer.expiresAt().isAfter(now)) {
            throw ApiException.conflict("Offer deadline has passed");
        }

        var overlap = PickupWindowOverlap.compute(
                listing.pickupStartAt(),
                listing.pickupEndAt(),
                ngoProfile.dailyPickupStart(),
                ngoProfile.dailyPickupEnd())
                .orElseThrow(() -> ApiException.conflict("NGO pickup window no longer overlaps listing window"));

        String pickupCode = PickupCodeGenerator.generate();
        int updated = offerRepository.markAccepted(
                offer.id(),
                OffsetDateTime.ofInstant(overlap.start(), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(overlap.end(), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(now, ZoneOffset.UTC),
                pickupCode);
        if (updated != 1) {
            throw ApiException.conflict("Offer is no longer pending");
        }

        return offerRepository.findOfferForNgoById(offer.id())
                .orElseThrow(() -> ApiException.notFound("Offer not found"));
    }

    @Transactional
    public NgoOfferResponse declineOffer(long offerId, long ngoUserId) {
        var locked = lockListingAndVerifyOfferOwnership(offerId, ngoUserId);
        ListingResponse listing = locked.listing();
        DonationOfferRecord offer = locked.offer();

        Instant now = clock.instant();
        if (listing.status() != ListingStatus.OPEN || !now.isBefore(listing.pickupEndAt())) {
            throw ApiException.conflict("Listing is no longer open");
        }
        if (offer.status() != OfferStatus.PENDING) {
            throw ApiException.conflict("Offer is no longer pending");
        }
        if (!offer.expiresAt().isAfter(now)) {
            throw ApiException.conflict("Offer deadline has passed");
        }

        int updated = offerRepository.markDeclined(offer.id(), OffsetDateTime.ofInstant(now, ZoneOffset.UTC));
        if (updated != 1) {
            throw ApiException.conflict("Offer is no longer pending");
        }

        matchingService.dispatchNextOffer(listing);

        return offerRepository.findOfferForNgoById(offer.id())
                .orElseThrow(() -> ApiException.notFound("Offer not found"));
    }

    private LockedOfferContext lockListingAndVerifyOfferOwnership(long offerId, long ngoUserId) {
        long listingId = offerRepository.findListingIdByOfferId(offerId)
                .orElseThrow(() -> ApiException.notFound("Offer not found"));

        ListingResponse listing = listingRepository.findByIdForUpdate(listingId)
                .orElseThrow(() -> ApiException.notFound("Listing not found"));

        DonationOfferRecord offer = offerRepository.findById(offerId)
                .orElseThrow(() -> ApiException.notFound("Offer not found"));

        if (!offer.ngoId().equals(ngoUserId)) {
            throw ApiException.forbidden("You do not own this offer");
        }
        return new LockedOfferContext(listing, offer);
    }

    private record LockedOfferContext(ListingResponse listing, DonationOfferRecord offer) {
    }
}
