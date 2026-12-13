package de.billery.saas.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.SystemEnvironmentPropertySource;

/** Exercises the actual Spring configuration with the variable names passed by Compose. */
class InvitationAccountsConfigTest {

  private static AnnotationConfigApplicationContext context(
      String token, String url, String issuer) {
    var context = new AnnotationConfigApplicationContext();
    var environment = context.getEnvironment();
    environment.setActiveProfiles("saas");
    environment
        .getPropertySources()
        .addFirst(
            new SystemEnvironmentPropertySource(
                "compose",
                Map.of(
                    "BILLERY_ZITADEL_TOKEN", token,
                    "BILLERY_ZITADEL_ORGANIZATION_ID", "org-1",
                    "BILLERY_ZITADEL_URL", url,
                    "BILLERY_OIDC_ISSUER", issuer,
                    "BILLERY_SECURITY_ISSUERS",
                        " https://first.example/realm/ ,https://second.example")));
    context.register(SignInIssuer.class, ZitadelAccounts.class);
    return context;
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "https://login.example"})
  void aTokenRequiresAnExplicitApiUrlEvenWithTrustedOrExplicitIssuers(String issuer) {
    try (var context = context("test", "", issuer)) {
      var failure = assertThrows(BeanCreationException.class, context::refresh);
      assertTrue(failure.getMostSpecificCause().getMessage().contains("BILLERY_ZITADEL_URL"));
    }
  }

  @Test
  void theApiAndLoginAreConfiguredIndependently() {
    try (var context = context("test", "https://api.example/realm/", "https://login.example")) {
      context.refresh();
      assertInstanceOf(ZitadelAccounts.class, context.getBean(InvitationAccounts.class));
      assertEquals("https://login.example", context.getBean(SignInIssuer.class).value());
    }
  }

  @Test
  void anEmptyTokenLeavesProvisioningOptional() {
    try (var context = context("", "", "")) {
      context.refresh();
      assertTrue(context.getBeansOfType(InvitationAccounts.class).isEmpty());
      assertEquals("https://first.example/realm/", context.getBean(SignInIssuer.class).value());
    }
  }

  @Test
  void anAlternativeAdapterWorksWithoutZitadel() {
    try (var context = context(" ", "", "")) {
      context.registerBean(
          InvitationAccounts.class, () -> email -> InvitationAccounts.Result.INVITED);
      context.refresh();
      assertEquals(
          InvitationAccounts.Result.INVITED,
          context.getBean(InvitationAccounts.class).prepare("user@example.test"));
    }
  }

  @Test
  void preservesTheConfiguredApiPath() {
    assertEquals(
        URI.create("https://api.example/realm/"),
        ZitadelAccounts.apiBase(" https://api.example/realm "));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        " ",
        "http://idp.test",
        "/relative",
        "https://idp.test/?query",
        "https://idp.test/#fragment",
        "https://user@idp.test"
      })
  void aTokenNeedsAnHttpsApiBase(String url) {
    assertThrows(IllegalStateException.class, () -> new ZitadelAccounts(url, "pat", "org"));
  }

  @Test
  void aTokenNeedsAnOrganization() {
    assertThrows(
        IllegalStateException.class, () -> new ZitadelAccounts("https://api.example", "pat", " "));
  }
}
