package com.foodsurplus.ngo;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.foodsurplus.security.AuthenticatedUser;

/**
 * Authenticated NGO endpoints for submitting and checking the signed-in NGO's profile.
 */
@RestController
@RequestMapping("/ngo")
public class NgoController {

    private final NgoProfileService ngoProfileService;

    public NgoController(NgoProfileService ngoProfileService) {
        this.ngoProfileService = ngoProfileService;
    }

    @PostMapping("/profile")
    @ResponseStatus(HttpStatus.CREATED)
    public NgoProfileResponse submitProfile(
            JwtAuthenticationToken authentication,
            @Valid @RequestBody SubmitNgoProfileRequest request) {
        return ngoProfileService.submitProfile(AuthenticatedUser.extractUserId(authentication), request);
    }

    @GetMapping("/profile")
    public NgoProfileResponse getOwnProfile(JwtAuthenticationToken authentication) {
        return ngoProfileService.getOwnProfile(AuthenticatedUser.extractUserId(authentication));
    }
}
