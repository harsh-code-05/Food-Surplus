package com.foodsurplus.auth;

import java.util.Optional;

import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import com.foodsurplus.common.ApiException;
import com.foodsurplus.common.EmailNormalizer;
import com.foodsurplus.common.PostgresErrors;
import com.foodsurplus.security.JwtTokenService;
import com.foodsurplus.user.UserRecord;
import com.foodsurplus.user.UserRepository;
import com.foodsurplus.user.UserRole;

/**
 * Handles account registration, password login, and stateless Google Sign-In issuing JWTs.
 */
@Service
public class AuthService {

    private static final String DUPLICATE_EMAIL_MESSAGE = "An account with this email already exists";
    private static final int MAX_DISPLAY_NAME_LENGTH = 150;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtTokenService jwtTokenService;
    private final GoogleIdTokenVerifier googleIdTokenVerifier;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            AuthenticationManager authenticationManager,
            JwtTokenService jwtTokenService,
            GoogleIdTokenVerifier googleIdTokenVerifier) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.jwtTokenService = jwtTokenService;
        this.googleIdTokenVerifier = googleIdTokenVerifier;
    }

    @Transactional
    public UserResponse register(RegisterRequest request) {
        if (request.role() == UserRole.ADMIN) {
            throw ApiException.badRequest("Public registration is only permitted for PROVIDER, NGO, and CUSTOMER roles");
        }

        String normalizedEmail = EmailNormalizer.normalize(request.email());
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw ApiException.conflict(DUPLICATE_EMAIL_MESSAGE);
        }

        String passwordHash = passwordEncoder.encode(request.password());
        try {
            UserRecord created = userRepository.insert(
                    normalizedEmail,
                    passwordHash,
                    request.displayName(),
                    request.phone(),
                    request.role());
            return UserResponse.from(created);
        } catch (DataAccessException ex) {
            if (PostgresErrors.isUniqueViolation(ex)) {
                throw ApiException.conflict(DUPLICATE_EMAIL_MESSAGE);
            }
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        String normalizedEmail = EmailNormalizer.normalize(request.email());
        UserRecord user = userRepository.findByEmail(normalizedEmail).orElse(null);
        if (user == null || user.passwordHash() == null) {
            throw ApiException.unauthorized("Invalid email or password");
        }

        try {
            authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(normalizedEmail, request.password()));
        } catch (AuthenticationException ex) {
            throw ApiException.unauthorized("Invalid email or password");
        }

        return buildLoginResponse(user);
    }

    @Transactional
    public LoginResponse googleLogin(GoogleAuthRequest request) {
        if (request.role() == UserRole.ADMIN) {
            throw ApiException.badRequest("Public sign-in is only permitted for CUSTOMER, PROVIDER, and NGO roles");
        }

        GoogleUserClaims claims = googleIdTokenVerifier.verify(request.idToken());
        if (claims == null
                || !claims.emailVerified()
                || !StringUtils.hasText(claims.sub())
                || !StringUtils.hasText(claims.email())) {
            throw ApiException.unauthorized("Invalid Google token");
        }

        String googleSub = claims.sub().trim();
        String normalizedEmail = EmailNormalizer.normalize(claims.email());

        Optional<UserRecord> bySub = userRepository.findByGoogleSub(googleSub);
        if (bySub.isPresent()) {
            return buildLoginResponse(bySub.get());
        }

        Optional<UserRecord> byEmail = userRepository.findByEmail(normalizedEmail);
        if (byEmail.isPresent()) {
            UserRecord linked = linkOrVerifyGoogleAccount(byEmail.get(), googleSub);
            return buildLoginResponse(linked);
        }

        UserRole role = request.role() != null ? request.role() : UserRole.CUSTOMER;
        String displayName = resolveDisplayName(claims.displayName(), normalizedEmail);
        try {
            UserRecord created = userRepository.insertGoogleUser(normalizedEmail, googleSub, displayName, role);
            return buildLoginResponse(created);
        } catch (DataAccessException ex) {
            if (PostgresErrors.isUniqueViolation(ex)) {
                throw ApiException.conflict(DUPLICATE_EMAIL_MESSAGE);
            }
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public UserResponse getCurrentUser(long userId) {
        return userRepository.findById(userId)
                .map(UserResponse::from)
                .orElseThrow(() -> ApiException.unauthorized("Authenticated account no longer exists"));
    }

    private UserRecord linkOrVerifyGoogleAccount(UserRecord existing, String googleSub) {
        if (existing.googleSub() == null) {
            try {
                Optional<UserRecord> updated = userRepository.linkGoogleSub(existing.id(), googleSub);
                if (updated.isPresent()) {
                    return updated.get();
                }
            } catch (DataAccessException ex) {
                if (PostgresErrors.isUniqueViolation(ex)) {
                    throw ApiException.conflict("This Google account is already linked to another user");
                }
                throw ex;
            }

            UserRecord reloaded = userRepository.findById(existing.id())
                    .orElseThrow(() -> ApiException.unauthorized("Account no longer exists"));
            if (!googleSub.equals(reloaded.googleSub())) {
                throw ApiException.conflict("This email is already linked to another Google account");
            }
            return reloaded;
        }

        if (!googleSub.equals(existing.googleSub())) {
            throw ApiException.conflict("This email is already linked to another Google account");
        }
        return existing;
    }

    private LoginResponse buildLoginResponse(UserRecord user) {
        var issuedToken = jwtTokenService.issueToken(user);
        return new LoginResponse(
                issuedToken.token(),
                "Bearer",
                issuedToken.expiresInSeconds(),
                UserResponse.from(user));
    }

    private static String resolveDisplayName(String candidate, String normalizedEmail) {
        String resolved = StringUtils.hasText(candidate) ? candidate.trim() : "";
        if (!StringUtils.hasText(resolved)) {
            int atIndex = normalizedEmail.indexOf('@');
            resolved = atIndex > 0 ? normalizedEmail.substring(0, atIndex) : normalizedEmail;
        }
        if (resolved.length() > MAX_DISPLAY_NAME_LENGTH) {
            return resolved.substring(0, MAX_DISPLAY_NAME_LENGTH);
        }
        return resolved;
    }
}
