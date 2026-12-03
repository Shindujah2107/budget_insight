package com.moneyreserve.internal;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moneyreserve.config.InternalJobsProperties;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Cloud Scheduler caller check (Google OIDC identity token)")
class InternalJobCallerTest {

  private final GoogleTokens tokens = new GoogleTokens();

  private InternalJobCaller caller(String audience, String account) {
    InternalJobsProperties p = new InternalJobsProperties();
    p.setEnabled(true);
    p.setAudience(audience);
    p.setServiceAccount(account);
    return new InternalJobCaller(tokens.decoder(), p);
  }

  private final InternalJobCaller caller = caller(GoogleTokens.AUDIENCE, GoogleTokens.ACCOUNT);

  @Test
  @DisplayName("our scheduler's token is accepted")
  void accepted() {
    assertTrue(caller.allowed("Bearer " + tokens.valid()));
  }

  @Test
  @DisplayName("no token, or not a bearer token, is refused")
  void missing() {
    assertFalse(caller.allowed(null));
    assertFalse(caller.allowed("Basic abc"));
    assertFalse(caller.allowed("Bearer not-a-jwt"));
  }

  @Test
  @DisplayName("another audience, another account, another issuer or an unverified email is refused")
  void wrongClaims() {
    assertFalse(caller.allowed("Bearer " + tokens.token(Map.of("aud", "https://elsewhere.example"))));
    assertFalse(caller.allowed("Bearer " + tokens.token(Map.of("email", "someone@example.com"))));
    assertFalse(caller.allowed("Bearer " + tokens.token(Map.of("iss", "https://evil.example"))));
    assertFalse(caller.allowed("Bearer " + tokens.token(Map.of("email_verified", false))));
  }

  @Test
  @DisplayName("an expired token, or one signed with another key, is refused")
  void expiredOrForged() throws Exception {
    Date past = Date.from(Instant.now().minusSeconds(3600));
    assertFalse(caller.allowed("Bearer " + tokens.token(Map.of("exp", past))));
    assertFalse(caller.allowed("Bearer " + tokens.signedBy(new RSAKeyGenerator(2048).generate())));
  }

  @Test
  @DisplayName("nothing is accepted while audience or account is not configured")
  void notConfigured() {
    assertFalse(caller("", GoogleTokens.ACCOUNT).allowed("Bearer " + tokens.valid()));
    assertFalse(caller(GoogleTokens.AUDIENCE, " ").allowed("Bearer " + tokens.valid()));
  }
}
