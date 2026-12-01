package de.billery.saas.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import de.billery.config.AppVersion;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * {@link SaasConfigController}: the operator's imprint and privacy policy reach the app as {@code
 * legal} (Einstellungen → Impressum & Datenschutz), and only as {@code https} addresses.
 */
class SaasConfigControllerTest {

  private static SaasConfigController controller(String imprint, String privacy) {
    return new SaasConfigController(
        "",
        "https://id.example.com/realms/billery",
        "billery-spa",
        "openid",
        "billery-api",
        new AppVersion("0.4.0"),
        imprint,
        privacy);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, String> legal(SaasConfigController controller) {
    return (Map<String, String>) controller.config().get("legal");
  }

  @Test
  void passesTheConfiguredPagesOn() {
    Map<String, String> legal =
        legal(
            controller(
                " https://billery.example.com/impressum ",
                "https://billery.example.com/datenschutz"));
    assertEquals("https://billery.example.com/impressum", legal.get("imprintUrl"));
    assertEquals("https://billery.example.com/datenschutz", legal.get("privacyUrl"));
  }

  @Test
  void withoutSettingsThereAreNoLinks() {
    Map<String, String> legal = legal(controller("", null));
    assertEquals("", legal.get("imprintUrl"));
    assertEquals("", legal.get("privacyUrl"));
  }

  @Test
  void dropsAnythingThatIsNotAnHttpsAddress() {
    for (String bad :
        new String[] {
          "javascript:alert(1)",
          "http://billery.example.com/impressum",
          "/impressum",
          "https:///no-host",
          "data:text/html,<b>x</b>",
          "not a url"
        }) {
      assertEquals("", legal(controller(bad, bad)).get("imprintUrl"), bad);
      assertEquals("", legal(controller(bad, bad)).get("privacyUrl"), bad);
    }
  }

  @Test
  void keepsTheSignInSettings() {
    Map<String, Object> config = controller("", "").config();
    assertEquals("saas", config.get("mode"));
    assertEquals("0.4.0", config.get("version"));
    assertEquals(
        "https://id.example.com/realms/billery", ((Map<?, ?>) config.get("oidc")).get("issuer"));
  }
}
