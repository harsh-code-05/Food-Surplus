package com.foodsurplus.ngo;

import java.util.List;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.foodsurplus.common.ApiException;
import com.foodsurplus.common.PostgresErrors;

/**
 * Coordinates NGO profile creation, lookup, and atomic admin verification transitions.
 */
@Service
public class NgoProfileService {

    private static final String DUPLICATE_PROFILE_MESSAGE = "An NGO profile already exists for this account";
    private static final String DUPLICATE_REGISTRATION_MESSAGE =
            "An NGO profile with this registration number already exists";

    private final NgoProfileRepository repository;

    public NgoProfileService(NgoProfileRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public NgoProfileResponse submitProfile(long ngoUserId, SubmitNgoProfileRequest request) {
        if (repository.existsByUserId(ngoUserId)) {
            throw ApiException.conflict(DUPLICATE_PROFILE_MESSAGE);
        }
        if (repository.existsByRegistrationNumber(request.registrationNumber())) {
            throw ApiException.conflict(DUPLICATE_REGISTRATION_MESSAGE);
        }

        try {
            return repository.insert(ngoUserId, request);
        } catch (DataAccessException ex) {
            if (PostgresErrors.isUniqueViolation(ex)) {
                if (PostgresErrors.mentionsConstraint(ex, "ngo_profiles_registration_unique")) {
                    throw ApiException.conflict(DUPLICATE_REGISTRATION_MESSAGE);
                }
                throw ApiException.conflict(DUPLICATE_PROFILE_MESSAGE);
            }
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public NgoProfileResponse getOwnProfile(long ngoUserId) {
        return repository.findByUserId(ngoUserId)
                .orElseThrow(() -> ApiException.notFound("NGO profile not found"));
    }

    @Transactional(readOnly = true)
    public List<NgoProfileResponse> listProfiles(VerificationStatus status) {
        return repository.findAll(status);
    }

    @Transactional
    public NgoProfileResponse reviewProfile(long ngoUserId, VerificationStatus decision, long adminUserId) {
        if (decision != VerificationStatus.APPROVED && decision != VerificationStatus.REJECTED) {
            throw ApiException.badRequest("Review decision status must be APPROVED or REJECTED");
        }

        var updated = repository.reviewIfPending(ngoUserId, decision, adminUserId);
        if (updated.isPresent()) {
            return updated.get();
        }

        var existingStatus = repository.findStatusByUserId(ngoUserId)
                .orElseThrow(() -> ApiException.notFound("NGO profile not found"));
        throw ApiException.conflict("NGO profile has already been reviewed with status " + existingStatus);
    }
}
