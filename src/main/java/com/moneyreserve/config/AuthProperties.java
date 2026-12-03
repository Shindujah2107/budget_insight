package com.moneyreserve.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * App sign-in: mobile number + SMS one-time code, after which this service issues its own JWTs.
 *
 * <p>Ships off, like every other flag here. With {@code enabled=false} the {@code /api/auth} routes
 * answer 404 and no bearer token is accepted, so a deployment that has not been given a signing key
 * behaves exactly as it did before this existed.
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "moneyreserve.auth")
public class AuthProperties {

  /** Master switch for the app sign-in routes and bearer-token authentication. */
  private boolean enabled = false;

  /**
   * HMAC key for signing access tokens and hashing one-time codes (HS256, at least 32 bytes).
   *
   * <p>No default. Comes from {@code BI_JWT_SECRET}; only the local profile supplies one. Rotating it signs
   * every customer out, which is the intended way to revoke all access tokens at once.
   */
  private String jwtSecret = "";

  /** Written into the {@code iss} claim and required on every token presented. */
  private String issuer = "moneyreserve-api";

  /** Access-token lifetime. Short, because an access token cannot be revoked before it expires. */
  private Duration accessTokenTtl = Duration.ofMinutes(15);

  /**
   * Refresh-token lifetime. Each use replaces the token with a new one for the full lifetime, so
   * this is the idle limit (the app unused this long signs in again with a code), not a cap.
   */
  private Duration refreshTokenTtl = Duration.ofDays(90);

  /**
   * How long a just-rotated refresh token may be presented again without ending the sign-in. A
   * phone that refreshes twice at once, or loses the answer to a refresh, sends the old token a
   * second time within seconds; inside this window, and only while the sign-in still has a live
   * newer token, it gets another token pair in the same session. Later, or after a log-out, reuse
   * still revokes every session of that sign-in. Zero turns the window off.
   */
  private Duration refreshReuseGrace = Duration.ofSeconds(30);


  /**
   * Mobile numbers that are given the SUPER_ADMIN role (the admin API) when they sign in. Any
   * format the sign-in screens accept; compared in E.164. Removing a number demotes it to
   * CUSTOMER on that user's next sign-in or token refresh.
   */
  private List<String> superAdminPhones = new ArrayList<>();

  private Otp otp = new Otp();

  private Sms sms = new Sms();

  /** Test numbers that sign in with a secret test code instead of an SMS (test server only). */
  private TestSignIn testSignIn = new TestSignIn();

  /**
   * Sign-in for listed test numbers without an SMS, while the SMS sender is not usable yet (for
   * example a sender ID waiting for approval). Only those numbers skip the SMS; they type a secret
   * code kept in Secret Manager instead, under the same attempt, resend and rate limits. Off unless
   * {@code enabled}; inactive after {@code expires}; {@link AuthDevModeGuard} refuses to start with
   * it on any profile other than cloudrun (and test, for the automated tests).
   */
  @Getter
  @Setter
  public static class TestSignIn {
    private boolean enabled = false;
    /** E.164 numbers (or local 07… numbers), comma separated in OTP_TEST_NUMBERS. */
    private List<String> numbers = new ArrayList<>();
    /** The shared test code; must have the normal code length. */
    private String code = "";
    /** After this moment the numbers need a real SMS again. Required when enabled. */
    private java.time.OffsetDateTime expires;
  }

  /** Who sends the sign-in codes. */
  @Getter
  @Setter
  public static class Sms {
    /**
     * {@code log} writes each code to the application log instead of sending it (local and test
     * only, enforced by {@link AuthDevModeGuard}); {@code textlk} sends real SMS through Text.lk.
     */
    private String provider = "log";

    private TextLk textLk = new TextLk();
  }

  /** Text.lk, the Sri Lankan SMS gateway (https://text.lk/docs/send-sms/). */
  @Getter
  @Setter
  public static class TextLk {
    private String baseUrl = "https://app.text.lk/api/v3";
    /** API token, sent as a bearer token. A secret: from {@code TEXTLK_API_TOKEN}, never logged. */
    private String apiToken = "";
    /** The sender ID Text.lk approved for this account, at most 11 characters. */
    private String senderId = "";
    private Duration timeout = Duration.ofSeconds(10);
  }

  @Getter
  @Setter
  public static class Otp {
    private int length = 6;
    private Duration ttl = Duration.ofMinutes(5);
    /** Wrong guesses allowed on one code before it is burnt and a new one must be requested. */
    private int maxAttempts = 5;
    /** Minimum gap between two codes sent to the same number. */
    private Duration resendInterval = Duration.ofSeconds(30);
    /**
     * Codes one number may be asked for per hour, whatever the purpose. Caps SMS cost and abuse.
     * Since V1.32.0 every request counts, also one whose SMS could not be sent.
     */
    private int maxSendsPerHour = 10;

    /**
     * Code requests one network address may make per hour, for any numbers (0 = no limit). Stops
     * one device asking codes for many numbers. Mobile networks put many phones behind one
     * address, so keep this well above what one person needs. Behind a reverse proxy, set
     * {@code server.forward-headers-strategy=native} so the customer's address is the one counted.
     */
    private int maxSendsPerHourPerIp = 10;

    /** Code requests in total per 24 hours before sign-in SMS stop (0 = no cap). A cost guard. */
    private int maxSendsPerDay = 3000;

    /** Logged as a warning when the day's requests reach this share of the daily cap. */
    private int dailyAlertPct = 80;
    /**
     * A fixed code used instead of a random one. Local development only:
     * {@link AuthDevModeGuard} refuses to start with this set on any other profile.
     */
    private String fixedCode = "";
  }
}
