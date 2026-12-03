package com.moneyreserve.internal;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/** Signs tokens shaped like Google's OIDC identity tokens with a local key, for tests. */
final class GoogleTokens {

  static final String AUDIENCE = "https://rupeemate-test.example/internal/jobs";
  static final String ACCOUNT = "scheduler@rupeemate-test.iam.gserviceaccount.com";

  private final RSAKey key;

  GoogleTokens() {
    try {
      key = new RSAKeyGenerator(2048).keyID("test").generate();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  JwtDecoder decoder() {
    try {
      return NimbusJwtDecoder.withPublicKey(key.toRSAPublicKey()).build();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  String valid() {
    return token(Map.of());
  }

  /** A valid token with some claims replaced (null removes the claim). */
  String token(Map<String, Object> changes) {
    return token(changes, key);
  }

  String signedBy(RSAKey other) {
    return token(Map.of(), other);
  }

  private static String token(Map<String, Object> changes, RSAKey signer) {
    Instant now = Instant.now();
    JWTClaimsSet.Builder claims =
        new JWTClaimsSet.Builder()
            .issuer("https://accounts.google.com")
            .audience(AUDIENCE)
            .claim("email", ACCOUNT)
            .claim("email_verified", true)
            .subject("1234567890")
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(3600)));
    changes.forEach(claims::claim);
    try {
      SignedJWT jwt =
          new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims.build());
      jwt.sign(new RSASSASigner(signer));
      return jwt.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }
}
