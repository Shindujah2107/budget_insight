package com.moneyreserve.internal;

import com.moneyreserve.config.InternalJobsProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/** Google's public keys, fetched and cached by Nimbus, check the Cloud Scheduler tokens. */
@Configuration
@ConditionalOnProperty(prefix = "moneyreserve.internal-jobs", name = "enabled", havingValue = "true")
public class InternalJobsConfig {

  @Bean
  InternalJobCaller internalJobCaller(InternalJobsProperties properties) {
    NimbusJwtDecoder decoder =
        NimbusJwtDecoder.withJwkSetUri(properties.getJwkSetUri())
            .jwsAlgorithm(SignatureAlgorithm.RS256)
            .build();
    return new InternalJobCaller(decoder, properties);
  }
}
