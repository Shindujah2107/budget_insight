package com.moneyreserve.config;

import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Refuses to run app sign-in with development shortcuts outside local and test, and refuses to run
 * it at all without a usable signing key.
 *
 * <p>The two shortcuts are a fixed one-time code and the log SMS sender (the only sender for now),
 * which writes each code to the application log. Either one in a deployed environment would let anyone with log
 * access, or anyone who knows the fixed code, sign in as any customer. Fail-closed like {@link
 * InsightsStubModeGuard}: an explicit list of permitted profiles, so a new profile is protected
 * without anyone remembering to add it.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuthDevModeGuard {

  private static final Set<String> DEV_PERMITTED_PROFILES = Set.of("local", "test");
  private static final int MIN_SECRET_BYTES = 32;

  private final AuthProperties auth;
  private final Environment environment;

  @EventListener(ApplicationReadyEvent.class)
  public void verify() {
    if (!auth.isEnabled()) {
      log.info("App sign-in: enabled=false");
      return;
    }
    if (auth.getJwtSecret() == null
        || auth.getJwtSecret().getBytes(java.nio.charset.StandardCharsets.UTF_8).length
            < MIN_SECRET_BYTES) {
      throw new IllegalStateException(
          "moneyreserve.insights.auth.enabled is true but jwt-secret (BI_JWT_SECRET) is missing or "
              + "shorter than "
              + MIN_SECRET_BYTES
              + " bytes.");
    }
    boolean fixedCode =
        auth.getOtp().getFixedCode() != null && !auth.getOtp().getFixedCode().isBlank();
    String provider = auth.getSms().getProvider() == null ? "log" : auth.getSms().getProvider();
    boolean realSms = "textlk".equalsIgnoreCase(provider);
    if (realSms) {
      AuthProperties.TextLk textLk = auth.getSms().getTextLk();
      if (isBlank(textLk.getApiToken()) || isBlank(textLk.getSenderId())) {
        throw new IllegalStateException(
            "moneyreserve.auth.sms.provider is textlk but TEXTLK_API_TOKEN or TEXTLK_SENDER_ID is"
                + " missing.");
      }
      if (textLk.getSenderId().length() > 11) {
        throw new IllegalStateException("TEXTLK_SENDER_ID can be at most 11 characters.");
      }
    } else if (!"log".equalsIgnoreCase(provider)) {
      throw new IllegalStateException(
          "moneyreserve.auth.sms.provider must be log or textlk, not '" + provider + "'.");
    }
    List<String> active = List.of(environment.getActiveProfiles());
    boolean devProfile = !active.isEmpty() && DEV_PERMITTED_PROFILES.containsAll(active);
    if (!devProfile && (!realSms || fixedCode)) {
      // The log sender writes codes to the log, and a fixed code would let anyone sign in.
      log.error(
          "App sign-in with the log SMS sender or a fixed code only runs on local/test; profiles {}",
          active);
      throw new IllegalStateException(
          "Outside local/test, app sign-in needs a real SMS sender (SMS_PROVIDER=textlk) and no"
              + " fixed code.");
    }
    verifyTestSignIn(active);
    log.info(
        "App sign-in: enabled=true, sms={}, fixedCode={}, accessTtl={}, refreshTtl={}",
        realSms ? "textlk" : "log",
        fixedCode,
        auth.getAccessTokenTtl(),
        auth.getRefreshTokenTtl());
  }

  /** Profiles test numbers may run on: the Cloud Run test server, and the automated tests. */
  private static final Set<String> TEST_SIGN_IN_PROFILES = Set.of("cloudrun", "test");

  /** Longest a test-number window may stay open from start-up. */
  private static final java.time.Duration TEST_SIGN_IN_MAX_WINDOW = java.time.Duration.ofDays(31);

  /**
   * Test numbers sign in without an SMS, so they are fenced in: only on the cloudrun (or test)
   * profile, never with "prod" in any profile name, only with a code of the normal length, and only
   * until an expiry no more than 31 days away. Anything else stops the start-up.
   */
  private void verifyTestSignIn(List<String> active) {
    AuthProperties.TestSignIn test = auth.getTestSignIn();
    if (test == null || !test.isEnabled()) {
      return;
    }
    boolean allowedProfile =
        active.stream().anyMatch(TEST_SIGN_IN_PROFILES::contains)
            && active.stream().noneMatch(p -> p.toLowerCase(java.util.Locale.ROOT).contains("prod"));
    if (!allowedProfile) {
      throw new IllegalStateException(
          "OTP_TEST_ENABLED is only allowed on the cloudrun test server; profiles " + active);
    }
    String code = test.getCode() == null ? "" : test.getCode().trim();
    if (code.length() != auth.getOtp().getLength() || !code.chars().allMatch(Character::isDigit)) {
      throw new IllegalStateException(
          "OTP_TEST_CODE must be " + auth.getOtp().getLength() + " digits.");
    }
    if (test.getNumbers() == null || test.getNumbers().stream().allMatch(TestNumbers::blank)) {
      throw new IllegalStateException("OTP_TEST_ENABLED needs OTP_TEST_NUMBERS.");
    }
    java.time.OffsetDateTime now = java.time.OffsetDateTime.now();
    if (test.getExpires() == null || test.getExpires().isAfter(now.plus(TEST_SIGN_IN_MAX_WINDOW))) {
      throw new IllegalStateException(
          "OTP_TEST_EXPIRES is required and at most 31 days ahead (for example 2026-11-30T23:59+05:30).");
    }
    if (!now.isBefore(test.getExpires())) {
      log.warn("Test sign-in numbers expired at {}: they need a real SMS again", test.getExpires());
      return;
    }
    log.warn(
        "TEST SIGN-IN ACTIVE: {} test number(s) sign in with the test code instead of an SMS until {}."
            + " Turn off with OTP_TEST_ENABLED=false.",
        test.getNumbers().stream().filter(n -> !TestNumbers.blank(n)).count(),
        test.getExpires());
  }

  private static final class TestNumbers {
    static boolean blank(String n) {
      return n == null || n.isBlank();
    }
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }
}
