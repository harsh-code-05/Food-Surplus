package com.foodsurplus.offer;

import java.util.List;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.foodsurplus.security.AuthenticatedUser;

/**
 * Authenticated NGO endpoints for inspecting, accepting, and declining assigned donation offers.
 */
@RestController
@RequestMapping("/ngo")
public class NgoOfferController {

    private final NgoOfferService ngoOfferService;

    public NgoOfferController(NgoOfferService ngoOfferService) {
        this.ngoOfferService = ngoOfferService;
    }

    @GetMapping("/offers")
    public List<NgoOfferResponse> listOwnOffers(JwtAuthenticationToken authentication) {
        return ngoOfferService.listOwnOffers(AuthenticatedUser.extractUserId(authentication));
    }

    @PostMapping("/offers/{offerId}/accept")
    public NgoOfferResponse acceptOffer(
            @PathVariable Long offerId,
            JwtAuthenticationToken authentication) {
        return ngoOfferService.acceptOffer(offerId, AuthenticatedUser.extractUserId(authentication));
    }

    @PostMapping("/offers/{offerId}/decline")
    public NgoOfferResponse declineOffer(
            @PathVariable Long offerId,
            JwtAuthenticationToken authentication) {
        return ngoOfferService.declineOffer(offerId, AuthenticatedUser.extractUserId(authentication));
    }
}
