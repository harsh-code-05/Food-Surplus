package com.foodsurplus.ngo;

import java.util.List;

import jakarta.validation.Valid;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.foodsurplus.security.AuthenticatedUser;

/**
 * Admin endpoints for inspecting NGO verification queues and approving/rejecting pending profiles.
 */
@RestController
@RequestMapping("/admin/ngos")
public class AdminNgoController {

    private final NgoProfileService ngoProfileService;

    public AdminNgoController(NgoProfileService ngoProfileService) {
        this.ngoProfileService = ngoProfileService;
    }

    @GetMapping
    public List<NgoProfileResponse> listNgos(@RequestParam(required = false) VerificationStatus status) {
        return ngoProfileService.listProfiles(status);
    }

    @PatchMapping("/{id}/verification")
    public NgoProfileResponse reviewNgo(
            @PathVariable Long id,
            JwtAuthenticationToken authentication,
            @Valid @RequestBody ReviewNgoRequest request) {
        return ngoProfileService.reviewProfile(
                id,
                request.status(),
                AuthenticatedUser.extractUserId(authentication));
    }
}
