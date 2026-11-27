package com.foodsurplus.security;

import java.time.Clock;
import java.time.Instant;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import com.foodsurplus.user.UserRecord;

/**
 * Issues expiring, signed HS256 JWT access tokens containing user identity and role claims.
 */
@Service
public class JwtTokenService {

    private final JwtEncoder jwtEncoder;
    private final JwtProperties properties;
    private final Clock clock;

    public JwtTokenService(JwtEncoder jwtEncoder, JwtProperties properties, Clock clock) {
        this.jwtEncoder = jwtEncoder;
        this.properties = properties;
        this.clock = clock;
    }

    public IssuedToken issueToken(UserRecord user) {
        Instant now = clock.instant();
        Instant expiresAt = now.plusSeconds(properties.expirationSeconds());

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(properties.issuer())
                .subject(String.valueOf(user.id()))
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim("email", user.email())
                .claim("role", user.role().name())
                .build();

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String tokenValue = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(tokenValue, properties.expirationSeconds(), expiresAt);
    }

    public record IssuedToken(String token, long expiresInSeconds, Instant expiresAt) {
        @Override
        public String toString() {
            return "IssuedToken[token=REDACTED, expiresInSeconds=" + expiresInSeconds + ", expiresAt=" + expiresAt + "]";
        }
    }
}
