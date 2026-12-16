package com.foodsurplus.offer;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.foodsurplus.listing.ListingMode;
import com.foodsurplus.listing.ListingRepository;
import com.foodsurplus.listing.ListingStatus;
import com.foodsurplus.matching.DonationMatchingService;
import com.foodsurplus.matching.MatchingProperties;
import com.foodsurplus.order.CustomerOrderRepository;

/**
 * Periodically expires overdue PENDING donation offers and transitions expired SELL listings
 * into DONATE fallback (or EXPIRED if no viable pickup window/servings remain), using short
 * per-listing transactions locked via {@code FOR UPDATE}.
 */
@Service
public class DonationOfferTimeoutService {

    private final DonationOfferRepository offerRepository;
    private final ListingRepository listingRepository;
    private final CustomerOrderRepository customerOrderRepository;
    private final DonationMatchingService matchingService;
    private final MatchingProperties matchingProperties;
    private final TransactionTemplate requiresNewTx;
    private final Clock clock;

    public DonationOfferTimeoutService(
            DonationOfferRepository offerRepository,
            ListingRepository listingRepository,
            CustomerOrderRepository customerOrderRepository,
            DonationMatchingService matchingService,
            MatchingProperties matchingProperties,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.offerRepository = offerRepository;
        this.listingRepository = listingRepository;
        this.customerOrderRepository = customerOrderRepository;
        this.matchingService = matchingService;
        this.matchingProperties = matchingProperties;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.matching.timeout-poll-ms:30000}")
    public void scheduledExpireAndCascade() {
        processExpiredOffers();
    }

    @Scheduled(fixedDelayString = "${app.matching.timeout-poll-ms:30000}")
    public void scheduledSellFallbacks() {
        processSellFallbacks();
    }

    public int processExpiredOffers() {
        OffsetDateTime queryCutoff = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        var candidates = offerRepository.findExpiredPendingOffers(queryCutoff);
        int expiredCount = 0;

        for (var candidate : candidates) {
            Boolean processed = requiresNewTx.execute(status -> processSingleOffer(candidate));
            if (Boolean.TRUE.equals(processed)) {
                expiredCount++;
            }
        }
        return expiredCount;
    }

    public int processSellFallbacks() {
        OffsetDateTime queryCutoff = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        var candidateIds = listingRepository.findExpiredOpenSellListingIds(queryCutoff);
        int processedCount = 0;

        for (Long listingId : candidateIds) {
            Boolean processed = requiresNewTx.execute(status -> processSingleSellFallback(listingId));
            if (Boolean.TRUE.equals(processed)) {
                processedCount++;
            }
        }
        return processedCount;
    }

    private boolean processSingleOffer(DonationOfferRepository.ExpiredOfferCandidate candidate) {
        var listingOpt = listingRepository.findByIdForUpdate(candidate.listingId());
        if (listingOpt.isEmpty()) {
            return false;
        }
        var listing = listingOpt.get();

        var offerOpt = offerRepository.findById(candidate.offerId());
        if (offerOpt.isEmpty()) {
            return false;
        }
        var offer = offerOpt.get();

        Instant now = clock.instant();
        if (offer.status() != OfferStatus.PENDING || offer.expiresAt().isAfter(now)) {
            return false;
        }

        int updated = offerRepository.markExpired(offer.id(), OffsetDateTime.ofInstant(now, ZoneOffset.UTC));
        if (updated != 1) {
            return false;
        }

        if (listing.status() == ListingStatus.OPEN) {
            if (now.isBefore(listing.pickupEndAt())) {
                matchingService.dispatchNextOffer(listing);
            } else {
                listingRepository.markExpired(listing.id());
            }
        }
        return true;
    }

    private boolean processSingleSellFallback(long listingId) {
        var listingOpt = listingRepository.findByIdForUpdate(listingId);
        if (listingOpt.isEmpty()) {
            return false;
        }
        var listing = listingOpt.get();

        Instant now = clock.instant();
        if (listing.status() != ListingStatus.OPEN
                || listing.mode() != ListingMode.SELL
                || listing.sellUntil() == null
                || listing.sellUntil().isAfter(now)) {
            return false;
        }

        Instant minViableEnd = now.plusSeconds(matchingProperties.minDonateFallbackMinutes() * 60L);
        if (listing.autoDonate() && listing.remainingServings() != null
                && listing.remainingServings() > 0
                && !minViableEnd.isAfter(listing.pickupEndAt())) {
            var converted = listingRepository.convertSellToDonate(listing.id());
            converted.ifPresent(matchingService::dispatchNextOffer);
        } else if (now.isBefore(listing.pickupEndAt())
                && customerOrderRepository.hasReservedOrdersForListing(listing.id())) {
            // Keep sold-out SELL listing OPEN until pickupEndAt while customers still hold RESERVED orders.
            return false;
        } else {
            listingRepository.markExpired(listing.id());
        }
        return true;
    }
}
