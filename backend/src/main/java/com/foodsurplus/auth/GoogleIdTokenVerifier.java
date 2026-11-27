package com.foodsurplus.auth;

/**
 * Verifies a Google Identity Services ID token and returns trusted identity claims.
 */
public interface GoogleIdTokenVerifier {

    GoogleUserClaims verify(String idToken);
}
