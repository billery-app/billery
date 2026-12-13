package de.billery.saas.identity;

import java.util.Arrays;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** The effective OIDC issuer shared by the SPA configuration and optional account provisioning. */
@Component
@Profile("saas")
public final class SignInIssuer {
  private final String issuer;

  /**
   * @param configured explicit OIDC issuer, including a trailing slash if configured
   * @param trusted comma-separated trusted issuers, in preference order
   */
  public SignInIssuer(
      @Value("${billery.oidc.issuer:}") String configured,
      @Value("${billery.security.issuers:}") String trusted) {
    issuer =
        configured.isBlank()
            ? Arrays.stream(trusted.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .findFirst()
                .orElse("")
            : configured.trim();
  }

  /**
   * @return the explicit issuer or the first trusted issuer
   */
  public String value() {
    return issuer;
  }
}
