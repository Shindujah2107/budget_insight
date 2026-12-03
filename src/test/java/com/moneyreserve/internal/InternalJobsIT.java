package com.moneyreserve.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moneyreserve.config.InternalJobsProperties;
import com.moneyreserve.config.SchedulingConfig;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

/**
 * Cloud Run mode: no in-process timers; Cloud Scheduler starts the jobs through
 * {@code POST /internal/jobs/{name}} with its Google identity token, and nothing else can.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "moneyreserve.insights.jobs.timers=false",
      "moneyreserve.internal-jobs.enabled=true",
      "moneyreserve.internal-jobs.audience=" + GoogleTokens.AUDIENCE,
      "moneyreserve.internal-jobs.service-account=" + GoogleTokens.ACCOUNT
    })
@ActiveProfiles("test")
@Import(InternalJobsIT.LocalGoogleKeys.class)
@DisplayName("Jobs started by Cloud Scheduler (/internal/jobs)")
class InternalJobsIT {

  static final GoogleTokens TOKENS = new GoogleTokens();

  /** Our scheduler check, with a local key standing in for Google's published keys. */
  @TestConfiguration
  static class LocalGoogleKeys {
    @Bean
    @Primary
    InternalJobCaller testInternalJobCaller(InternalJobsProperties properties) {
      return new InternalJobCaller(TOKENS.decoder(), properties);
    }
  }

  @Autowired private TestRestTemplate rest;
  @Autowired private ApplicationContext context;

  private ResponseEntity<Map> post(String job, String token) {
    HttpHeaders headers = new HttpHeaders();
    if (token != null) headers.setBearerAuth(token);
    return rest.exchange("/internal/jobs/" + job, HttpMethod.POST, new HttpEntity<>(headers), Map.class);
  }

  @Test
  @DisplayName("each job runs when Cloud Scheduler calls with its token")
  void runsEachJob() {
    for (String job : new String[] {"retention", "aggregate-refresh", "bills"}) {
      ResponseEntity<Map> res = post(job, TOKENS.valid());
      assertEquals(200, res.getStatusCode().value(), job + ": " + res.getBody());
      assertEquals(job, res.getBody().get("job"));
    }
  }

  @Test
  @DisplayName("without the scheduler's token every job route is hidden (404), so is an unknown job")
  void refusedOrUnknown() {
    assertEquals(404, post("retention", null).getStatusCode().value());
    assertEquals(404, post("bills", TOKENS.token(Map.of("email", "someone@example.com"))).getStatusCode().value());
    assertEquals(404, post("drop-everything", TOKENS.valid()).getStatusCode().value());
  }

  @Test
  @DisplayName("an app user's sign-in token is not a scheduler token")
  void appTokenRefused() {
    assertEquals(404, post("retention", "eyJhbGciOiJIUzI1NiJ9.e30.x").getStatusCode().value());
  }

  @Test
  @DisplayName("timers off: Spring's scheduler is not started, so the instance can sleep")
  void noTimers() {
    assertTrue(context.getBeanNamesForType(SchedulingConfig.class).length == 0);
  }
}
