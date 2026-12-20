package de.billery.api.controller;

import de.billery.config.AppConfig;
import de.billery.config.AppVersion;
import de.billery.config.DemoMode;
import de.billery.db.Database;
import de.billery.desktop.BackupLocations;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tells the single-page app how it is operated, before it asks for anything else. A self-hosted
 * install has no sign-in; the SaaS profile answers the same path with its sign-in settings.
 */
@RestController
@Profile("!saas")
public class ClientConfigController {

  /**
   * A plain mail address: no spaces, no {@code ?}, {@code &}, {@code ,} or {@code ;} that would add
   * parameters.
   */
  private static final java.util.regex.Pattern PLAIN_ADDRESS =
      java.util.regex.Pattern.compile(
          "[A-Za-z0-9._+-]{1,64}@[A-Za-z0-9.-]{1,190}\\.[A-Za-z]{2,24}");

  private final Environment environment;
  private final DemoMode demo;
  private final AppVersion version;

  /**
   * @param environment tells whether the Spring profile {@code desktop} is active
   * @param demo whether this is the public demo ({@code BILLERY_DEMO})
   * @param version the released version of this build
   */
  public ClientConfigController(Environment environment, DemoMode demo, AppVersion version) {
    this.environment = environment;
    this.demo = demo;
    this.version = version;
  }

  /**
   * Returns the operating mode.
   *
   * @return {@code {"mode": "selfhost", "desktop": true|false, "demo": true|false, "version":
   *     "0.2.0"|"dev", "supportEmail": "it@example.com"|"", "legal": {"imprintUrl": …,
   *     "privacyUrl": …}}}; {@code demo} is the public demo (banner, tour in every session, mail
   *     switched off); {@code desktop} tells the SPA to show the desktop-only settings (backups):
   *     the Spring profile {@code desktop} with an H2 file database (the end-to-end tests run the
   *     profile on an in-memory database) and the window token of the Tauri shell ({@code
   *     DESKTOP_UI_TOKEN})
   */
  @GetMapping("/api/config")
  public Map<String, Object> config() {
    boolean desktopBackups =
        environment.matchesProfiles("desktop")
            && BackupLocations.forDatabase(Database.getUrl(), AppConfig.FILES_PATH) != null
            && !environment.getProperty("DESKTOP_UI_TOKEN", "").isEmpty();
    return Map.of(
        "mode",
        "selfhost",
        "desktop",
        desktopBackups,
        "demo",
        demo.isActive(),
        "version",
        version.version(),
        "supportEmail",
        supportEmail(),
        "legal",
        Map.of(
            "imprintUrl", httpsUrl("BILLERY_LEGAL_IMPRINT_URL"),
            "privacyUrl", httpsUrl("BILLERY_LEGAL_PRIVACY_URL")));
  }

  /**
   * The operator's imprint or privacy page (#36), for a self-hosted installation that the public
   * reaches, above all the demo: an absolute {@code https} address, otherwise empty (the link is
   * then not shown). An address with user information ({@code https://user:pass@…}) is refused as
   * well: {@code GET /api/config} is public and would hand out the credentials. Terms and
   * AV-Vertrag are a SaaS matter ({@code saas.legal.LegalDocuments}).
   */
  private String httpsUrl(String variable) {
    String value = environment.getProperty(variable, "").strip();
    try {
      java.net.URI uri = new java.net.URI(value);
      boolean linkable =
          "https".equalsIgnoreCase(uri.getScheme())
              && uri.getHost() != null
              && uri.getRawUserInfo() == null;
      return linkable ? value : "";
    } catch (java.net.URISyntaxException e) {
      return "";
    }
  }

  /**
   * The address Einstellungen → App & Hilfe → Hilfe offers for questions and bugs in a self-hosted
   * installation: {@code BILLERY_SUPPORT_EMAIL}, chosen by its operator (empty: no support card).
   * Anything that is not a plain address is ignored, so the page never builds a {@code mailto:}
   * with more in it. (The desktop app always offers the project's address; the demo has its
   * feedback form.)
   */
  private String supportEmail() {
    String address = environment.getProperty("BILLERY_SUPPORT_EMAIL", "").strip();
    return PLAIN_ADDRESS.matcher(address).matches() ? address : "";
  }
}
