package com.moneyreserve.internal;

import com.moneyreserve.config.InternalJobsProperties;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

/**
 * Decides whether a call to {@code /internal/jobs} comes from our Cloud Scheduler: a Google OIDC
 * identity token, signature checked against Google's keys, issued by Google, for our audience, for
 * our one service account, with a verified email, and not expired.
 */
@Slf4j
public class InternalJobCaller {

  private static final Set<String> GOOGLE_ISSUERS =
      Set.of("https://accounts.google.com", "accounts.google.com");

  private final JwtDecoder decoder;
  private final InternalJobsProperties properties;

  public InternalJobCaller(JwtDecoder decoder, InternalJobsProperties properties) {
    this.decoder = decoder;
    this.properties = properties;
  }

  /** True only for a valid token from the configured service account and audience. */
  public boolean allowed(String authorizationHeader) {
    String audience = properties.getAudience();
    String account = properties.getServiceAccount();
    if (audience == null || audience.isBlank() || account == null || account.isBlank()) {
      log.warn("Internal job refused: audience or service account not configured");
      return false;
    }
    if (authorizationHeader == null
        || !authorizationHeader.regionMatches(true, 0, "Bearer ", 0, 7)) {
      return false;
    }
    Jwt jwt;
    try {
      jwt = decoder.decode(authorizationHeader.substring(7).trim());
    } catch (JwtException ex) {
      log.warn("Internal job refused: token not accepted ({})", ex.getClass().getSimpleName());
      return false;
    }
    String issuer = jwt.getClaimAsString("iss");
    List<String> audiences = jwt.getAudience();
    String email = jwt.getClaimAsString("email");
    Object verified = jwt.getClaims().get("email_verified");
    boolean ok =
        issuer != null
            && GOOGLE_ISSUERS.contains(issuer)
            && audiences != null
            && audiences.contains(audience)
            && email != null
            && email.toLowerCase(Locale.ROOT).equals(account.toLowerCase(Locale.ROOT))
            && (Boolean.TRUE.equals(verified) || "true".equals(String.valueOf(verified)));
    if (!ok) {
      log.warn("Internal job refused: issuer, audience or caller does not match");
    }
    return ok;
  }
}
