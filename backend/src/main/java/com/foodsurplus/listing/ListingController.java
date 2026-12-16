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

import com.foodsurplus.common.ApiException;
import com.foodsurplus.order.VerifyPickupRequest;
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

    @PostMapping("/provider/ngos/nearby")
    public List<com.foodsurplus.matching.DonationMatchingService.Choice> nearbyNgos(
            @Valid @RequestBody CreateListingRequest request) {
        return listingService.nearby(request);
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
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double latitude,
            @RequestParam(required = false) Double lng,
            @RequestParam(required = false) Double longitude,
            @RequestParam(required = false) Double radiusKm) {
        double resolvedLat = resolveCoordinate("lat", lat, "latitude", latitude);
        double resolvedLng = resolveCoordinate("lng", lng, "longitude", longitude);
        return listingService.findNearbySellListings(resolvedLat, resolvedLng, radiusKm);
    }

    private static double resolveCoordinate(
            String primaryName,
            Double primary,
            String aliasName,
            Double alias) {
        if (primary == null && alias == null) {
            throw ApiException.badRequest("Missing required parameter '" + primaryName + "'");
        }
        if (primary != null && alias != null && Double.compare(primary, alias) != 0) {
            throw ApiException.badRequest("Conflicting '" + primaryName + "' and '" + aliasName + "' parameters");
        }
        return primary != null ? primary : alias;
    }

    @GetMapping("/provider/listings")
    public List<ListingResponse> listOwnListings(JwtAuthenticationToken authentication) {
        return listingService.listOwnListings(AuthenticatedUser.extractUserId(authentication));
    }

    @PostMapping("/provider/listings/{listingId}/complete")
    public ListingResponse completeListing(
            @PathVariable Long listingId,
            JwtAuthenticationToken authentication,
            @Valid @RequestBody VerifyPickupRequest request) {
        return listingService.completeListing(
                listingId, AuthenticatedUser.extractUserId(authentication), request.pickupCode());
    }
}
