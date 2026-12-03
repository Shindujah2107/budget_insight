package com.moneyreserve.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Jobs started from outside ({@code POST /internal/jobs/{name}}) instead of by in-process timers:
 * on Cloud Run the service sleeps when idle, so Cloud Scheduler calls in at the job times.
 *
 * <p>Each call carries a Google-signed OIDC identity token for one service account. The token's
 * audience must be {@link #audience} and its email {@link #serviceAccount}; anything else is
 * refused, so the routes are safe to leave on a public service.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "moneyreserve.internal-jobs")
public class InternalJobsProperties {

  /** Off by default; the cloudrun profile turns it on. */
  private boolean enabled = false;

  /** Expected {@code aud}: the URL Cloud Scheduler is told to use as the OIDC audience. */
  private String audience = "";

  /** Expected {@code email}: the service account Cloud Scheduler signs in as. */
  private String serviceAccount = "";

  /** Where Google publishes the keys its identity tokens are signed with. */
  private String jwkSetUri = "https://www.googleapis.com/oauth2/v3/certs";
}
