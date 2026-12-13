package de.billery.saas.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import de.billery.config.AppVersion;
import de.billery.saas.identity.SignInIssuer;
import de.billery.saas.legal.LegalDocuments;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * {@link SaasConfigController}: the sign-in settings and the operator's legal documents reach the
 * app ({@code legal}, shown under Einstellungen → Impressum & Datenschutz and at sign-up).
 */
class SaasConfigControllerTest {

  private static SaasConfigController controller(LegalDocuments legal) {
    return new SaasConfigController(
        new SignInIssuer("", "https://id.example.com/realms/billery,https://next.example.com"),
        "billery-spa",
        "openid",
        "billery-api",
        new AppVersion("0.4.0"),
        legal);
  }

  @Test
  void passesTheLegalDocumentsOn() {
    LegalDocuments legal =
        new LegalDocuments(
            "https://billery.example.com/impressum",
            "https://billery.example.com/datenschutz",
            "https://billery.example.com/agb",
            "2027-01",
            "https://billery.example.com/avv",
            "1.1");
    assertEquals(
        Map.of(
            "imprintUrl", "https://billery.example.com/impressum",
            "privacyUrl", "https://billery.example.com/datenschutz",
            "termsUrl", "https://billery.example.com/agb",
            "termsVersion", "2027-01",
            "dpaUrl", "https://billery.example.com/avv",
            "dpaVersion", "1.1"),
        controller(legal).config().get("legal"));
  }

  @Test
  void keepsTheSignInSettings() {
    Map<String, Object> config = controller(LegalDocuments.none()).config();
    assertEquals("saas", config.get("mode"));
    assertEquals("0.4.0", config.get("version"));
    assertEquals(
        "https://id.example.com/realms/billery", ((Map<?, ?>) config.get("oidc")).get("issuer"));
  }
}
