package com.foodsurplus.order;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.foodsurplus.common.ApiException;
import com.foodsurplus.common.PickupCodeGenerator;
import com.foodsurplus.listing.ListingMode;
import com.foodsurplus.listing.ListingRepository;
import com.foodsurplus.listing.ListingResponse;
import com.foodsurplus.listing.ListingStatus;

/**
 * Coordinates concurrency-safe customer SELL reservations and provider pickup code verification.
 */
@Service
public class CustomerOrderService {

    private static final int MAX_CODE_GENERATION_ATTEMPTS = 5;

    private final CustomerOrderRepository orderRepository;
    private final ListingRepository listingRepository;
    private final Clock clock;

    public CustomerOrderService(
            CustomerOrderRepository orderRepository,
            ListingRepository listingRepository,
            Clock clock) {
        this.orderRepository = orderRepository;
        this.listingRepository = listingRepository;
        this.clock = clock;
    }

    @Transactional
    public CustomerOrderResponse reserveOrder(long customerId, CreateCustomerOrderRequest request) {
        ListingResponse listing = listingRepository.findByIdForUpdate(request.listingId())
                .orElseThrow(() -> ApiException.notFound("Listing not found"));

        Instant now = clock.instant();
        if (listing.mode() != ListingMode.SELL) {
            throw ApiException.conflict("Orders can only be placed on SELL listings");
        }
        if (listing.status() != ListingStatus.OPEN) {
            throw ApiException.conflict("Listing is not OPEN");
        }
        if (listing.sellUntil() == null || !now.isBefore(listing.sellUntil())) {
            throw ApiException.conflict("Listing sell window has ended");
        }
        if (!now.isBefore(listing.pickupEndAt())) {
            throw ApiException.conflict("Listing pickup window has ended");
        }

        int requestedServings = request.servings();
        if (listing.remainingServings() == null || listing.remainingServings() < requestedServings) {
            throw ApiException.conflict("Not enough servings remaining");
        }

        int totalPriceInr;
        try {
            totalPriceInr = Math.multiplyExact(requestedServings, listing.discountedPriceInr());
        } catch (ArithmeticException ex) {
            throw ApiException.badRequest("Order total exceeds supported limit");
        }

        if (listingRepository.decrementRemainingServings(listing.id(), requestedServings) != 1) {
            throw ApiException.conflict("Not enough servings remaining");
        }

        OffsetDateTime createdAt = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        Long orderId = insertWithUniqueCode(listing.id(), customerId, requestedServings, totalPriceInr, createdAt);
        return orderRepository.findResponseById(orderId)
                .orElseThrow(() -> ApiException.notFound("Order not found"));
    }

    @Transactional(readOnly = true)
    public List<CustomerOrderResponse> listOwnOrders(long customerId) {
        return orderRepository.findByCustomerId(customerId);
    }

    @Transactional
    public CustomerOrderResponse cancel(long customerId, long orderId) {
        var order = orderRepository.ownedOrder(orderId, customerId)
                .orElseThrow(() -> ApiException.notFound("Order not found"));
        // Booking, fallback and collection all serialize on this same listing row.
        var listing = listingRepository.findByIdForUpdate(order.listingId())
                .orElseThrow(() -> ApiException.notFound("Listing not found"));
        if (listing.status() != ListingStatus.OPEN || listing.mode() != ListingMode.SELL
                || !clock.instant().isBefore(listing.sellUntil())) {
            throw ApiException.conflict("The cancellation window has closed");
        }
        if (orderRepository.cancel(orderId, customerId) != 1) {
            throw ApiException.conflict("Only a reserved order can be cancelled");
        }
        if (listingRepository.restoreServings(listing.id(), order.servings()) != 1) {
            throw ApiException.conflict("Could not restore servings");
        }
        return orderRepository.findResponseById(orderId).orElseThrow();
    }

    @Transactional
    public CustomerOrderResponse verifyPickup(long listingId, long providerId, VerifyPickupRequest request) {
        ListingResponse listing = listingRepository.findByIdForUpdate(listingId)
                .orElseThrow(() -> ApiException.notFound("Listing not found"));

        if (!listing.providerId().equals(providerId)) {
            throw ApiException.forbidden("You do not own this listing");
        }
        if (listing.status() != ListingStatus.OPEN) {
            throw ApiException.conflict("Listing is not OPEN");
        }

        CustomerOrderRecord order = orderRepository.findByListingIdAndPickupCode(listingId, request.pickupCode())
                .orElseThrow(() -> ApiException.notFound("Order not found for pickup code"));
        if (order.status() != CustomerOrderStatus.RESERVED) {
            throw ApiException.conflict("Order is already " + order.status());
        }

        if (!clock.instant().isBefore(listing.pickupEndAt())) {
            throw ApiException.conflict("Pickup window has ended");
        }
        OffsetDateTime pickedUpAt = OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        if (orderRepository.markPickedUp(order.id(), pickedUpAt) != 1) {
            throw ApiException.conflict("Order is no longer RESERVED");
        }

        listingRepository.completeIfFulfilled(listingId);

        return orderRepository.findResponseById(order.id())
                .orElseThrow(() -> ApiException.notFound("Order not found"));
    }

    private Long insertWithUniqueCode(
            long listingId,
            long customerId,
            int servings,
            int totalPriceInr,
            OffsetDateTime createdAt) {
        for (int attempt = 0; attempt < MAX_CODE_GENERATION_ATTEMPTS; attempt++) {
            String pickupCode = PickupCodeGenerator.generate();
            var inserted = orderRepository.insertReservedIfCodeFree(
                    listingId, customerId, servings, totalPriceInr, pickupCode, createdAt);
            if (inserted.isPresent()) {
                return inserted.get();
            }
        }
        throw new IllegalStateException("Failed to allocate unique pickup code for listing " + listingId);
    }
}
