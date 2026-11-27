package com.foodsurplus.listing;

import java.util.List;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.foodsurplus.security.AuthenticatedUser;

/**
 * REST endpoints for listing creation, nearby SELL discovery, and provider listing management.
 */
@RestController
public class ListingController {

    private final ListingService listingService;

    public ListingController(ListingService listingService) {
        this.listingService = listingService;
    }

    @PostMapping("/listings")
    @ResponseStatus(HttpStatus.CREATED)
    public ListingResponse createListing(
            JwtAuthenticationToken authentication,
            @Valid @RequestBody CreateListingRequest request) {
        return listingService.createListing(AuthenticatedUser.extractUserId(authentication), request);
    }

    @GetMapping("/listings/nearby")
    public List<NearbyListingResponse> findNearbySellListings(
            @RequestParam Double lat,
            @RequestParam Double lng,
            @RequestParam(required = false) Double radiusKm) {
        return listingService.findNearbySellListings(lat, lng, radiusKm);
    }

    @GetMapping("/provider/listings")
    public List<ListingResponse> listOwnListings(JwtAuthenticationToken authentication) {
        return listingService.listOwnListings(AuthenticatedUser.extractUserId(authentication));
    }

    @PostMapping("/provider/listings/{listingId}/complete")
    public ListingResponse completeListing(
            @PathVariable Long listingId,
            JwtAuthenticationToken authentication) {
        return listingService.completeListing(listingId, AuthenticatedUser.extractUserId(authentication));
    }
}
