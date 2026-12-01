package de.billery.saas.api;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The sign-in settings of the single-page app (public: they are needed before anyone is signed in,
 * and contain no secret: the app is a public OIDC client using the authorization-code flow with
 * PKCE), and the operator's legal pages: the imprint ({@code BILLERY_LEGAL_IMPRINT_URL}) and the
 * privacy policy ({@code BILLERY_LEGAL_PRIVACY_URL}), linked under Einstellungen → Impressum &
 * Datenschutz. Only {@code https} addresses are passed on; anything else is dropped with a warning,
 * so a mistyped setting can never become a {@code javascript:} link.
 */
@RestController
@Profile("saas")
public class SaasConfigController {

  private final String issuer;
  private final String clientId;
  private final String scope;
  private final String audience;
  private final String version;
  private final Map<String, String> legal;

  private static final Logger LOGGER = Logger.getLogger(SaasConfigController.class.getName());

  /**
   * Reads the settings.
   *
   * @param oidcIssuer the provider the app signs in at; defaults to the first trusted issuer
   * @param trustedIssuers the issuers the backend accepts tokens from
   * @param clientId the app's client id at the provider (required)
   * @param scope the requested scopes; {@code offline_access} lets the provider issue refresh
   *     tokens for the silent renewal
   * @param audience the audience the access token is requested for (always set: the backend
   *     requires it)
   * @param version the released version of this build
   * @param imprintUrl the operator's imprint page ({@code https}), empty for none
   * @param privacyUrl the operator's privacy policy ({@code https}), empty for none
   */
  public SaasConfigController(
      @Value("${billery.oidc.issuer:}") String oidcIssuer,
      @Value("${billery.security.issuers:}") String trustedIssuers,
      @Value("${billery.oidc.client-id}") String clientId,
      @Value("${billery.oidc.scope:openid profile email offline_access}") String scope,
      @Value("${billery.security.audience:}") String audience,
      de.billery.config.AppVersion version,
      @Value("${billery.legal.imprint-url:}") String imprintUrl,
      @Value("${billery.legal.privacy-url:}") String privacyUrl) {
    this.version = version.version();
    Map<String, String> pages = new LinkedHashMap<>();
    pages.put("imprintUrl", httpsOrEmpty("BILLERY_LEGAL_IMPRINT_URL", imprintUrl));
    pages.put("privacyUrl", httpsOrEmpty("BILLERY_LEGAL_PRIVACY_URL", privacyUrl));
    this.legal = Map.copyOf(pages);
    this.issuer =
        oidcIssuer.isBlank()
            ? Arrays.stream(trustedIssuers.split(",")).map(String::trim).findFirst().orElse("")
            : oidcIssuer.trim();
    this.clientId = clientId;
    this.scope = scope;
    this.audience = audience.trim();
  }

  /**
   * Returns the operating mode and the sign-in settings.
   *
   * @return mode {@code saas}, the version of this build, plus issuer, client id, scope and
   *     audience
   */
  @GetMapping("/api/config")
  public Map<String, Object> config() {
    Map<String, Object> oidc = new LinkedHashMap<>();
    oidc.put("issuer", issuer);
    oidc.put("clientId", clientId);
    oidc.put("scope", scope);
    oidc.put("audience", audience);
    return Map.of("mode", "saas", "version", version, "oidc", oidc, "legal", legal);
  }

  /**
   * An absolute {@code https} address with a host, or the empty string.
   *
   * @param name the setting, for the warning
   * @param value the configured address
   * @return the address, or {@code ""} when it is missing or not {@code https}
   */
  static String httpsOrEmpty(String name, String value) {
    String trimmed = value == null ? "" : value.trim();
    if (trimmed.isEmpty()) {
      return "";
    }
    try {
      URI uri = new URI(trimmed);
      if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null) {
        return uri.toString();
      }
    } catch (URISyntaxException e) {
      // reported below
    }
    LOGGER.log(
        Level.WARNING,
        "{0} is not an https address and is not linked: {1}",
        new Object[] {name, trimmed});
    return "";
  }
}
