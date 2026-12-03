package com.moneyreserve.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moneyreserve.config.AuthProperties;
import com.moneyreserve.repository.BiAuthOtpRepository;
import com.moneyreserve.service.sms.SmsSender;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

/**
 * Test numbers (test server only): a listed number signs in with the secret test code and no SMS;
 * every other number still gets a real SMS; the normal attempt limit applies; after the expiry the
 * listed number needs a real SMS again.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestSignInIT.CountingSms.class)
@DisplayName("Test numbers: sign-in without SMS while the sender ID waits for approval")
class TestSignInIT {

  static final String TEST_NUMBER = "+94770009001";
  static final String TEST_CODE = "582046";

  @TestConfiguration
  static class CountingSms {
    static final AtomicInteger SENT = new AtomicInteger();

    @Bean
    @Primary
    SmsSender countingSmsSender() {
      return (phone, text) -> SENT.incrementAndGet();
    }
  }

  @Autowired private TestRestTemplate rest;
  @Autowired private AuthProperties auth;
  @Autowired private BiAuthOtpRepository otps;
  @Autowired private ObjectMapper json;

  @BeforeEach
  void on() {
    AuthProperties.TestSignIn test = auth.getTestSignIn();
    test.setEnabled(true);
    test.setNumbers(List.of("0770009001"));
    test.setCode(TEST_CODE);
    test.setExpires(OffsetDateTime.now().plusDays(3));
    CountingSms.SENT.set(0);
  }

  @AfterEach
  void off() {
    auth.getTestSignIn().setEnabled(false);
    auth.getTestSignIn().setNumbers(List.of());
    auth.getTestSignIn().setCode("");
    auth.getTestSignIn().setExpires(null);
  }

  @Test
  @DisplayName("the listed number gets no SMS and signs in with the test code")
  void listedNumberSignsIn() throws Exception {
    ResponseEntity<String> sent = post("/api/auth/register", Map.of("fullName", "Test Owner", "phone", TEST_NUMBER));
    assertEquals(200, sent.getStatusCode().value(), sent.getBody());
    assertEquals(0, CountingSms.SENT.get(), "no SMS for a test number");

    ResponseEntity<String> ok = verify(TEST_NUMBER, TEST_CODE, "REGISTER");
    assertEquals(200, ok.getStatusCode().value(), ok.getBody());
    assertTrue(data(ok).get("accessToken").asText().length() > 20);
  }

  @Test
  @DisplayName("a wrong code still counts: five wrong guesses burn it, even the test code then")
  void attemptsStillLimited() throws Exception {
    String number = "+94770009002";
    auth.getTestSignIn().setNumbers(List.of(number));
    assertEquals(200, post("/api/auth/register", Map.of("fullName", "Test Two", "phone", number)).getStatusCode().value());
    for (int i = 0; i < 5; i++) {
      assertFalse(verify(number, "000000", "REGISTER").getStatusCode().is2xxSuccessful());
    }
    assertFalse(verify(number, TEST_CODE, "REGISTER").getStatusCode().is2xxSuccessful());
  }

  @Test
  @DisplayName("any other number gets a real SMS, and the test code does not work for it")
  void otherNumbersUnchanged() {
    String number = "+94770009003";
    assertEquals(200, post("/api/auth/register", Map.of("fullName", "Someone", "phone", number)).getStatusCode().value());
    assertEquals(1, CountingSms.SENT.get(), "a real SMS for a number not on the list");
    assertFalse(verify(number, TEST_CODE, "REGISTER").getStatusCode().is2xxSuccessful());
  }

  @Test
  @DisplayName("after the expiry the listed number needs a real SMS again")
  void expired() {
    String number = "+94770009004";
    auth.getTestSignIn().setNumbers(List.of(number));
    auth.getTestSignIn().setExpires(OffsetDateTime.now().minusMinutes(1));
    assertEquals(200, post("/api/auth/register", Map.of("fullName", "Late", "phone", number)).getStatusCode().value());
    assertEquals(1, CountingSms.SENT.get());
    assertFalse(verify(number, TEST_CODE, "REGISTER").getStatusCode().is2xxSuccessful());
  }

  private ResponseEntity<String> verify(String phone, String code, String purpose) {
    return post("/api/auth/verify", Map.of("phone", phone, "code", code, "purpose", purpose));
  }

  private ResponseEntity<String> post(String path, Object body) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
  }

  private JsonNode data(ResponseEntity<String> response) throws Exception {
    return json.readTree(response.getBody()).get("data");
  }
}
