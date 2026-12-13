package de.billery.saas.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.SystemEnvironmentPropertySource;

/** Exercises the actual Spring configuration with the variable names passed by Compose. */
class InvitationAccountsConfigTest {

  private static AnnotationConfigApplicationContext context(String token) {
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
                    "BILLERY_ZITADEL_URL", "",
                    "BILLERY_OIDC_ISSUER", "",
                    "BILLERY_SECURITY_ISSUERS",
                        " https://first.example/realm/ ,https://second.example")));
    context.register(SignInIssuer.class, ZitadelAccounts.class);
    return context;
  }

  @Test
  void theBetaAdapterUsesTheAppsDefaultIssuer() {
    try (var context = context("test")) {
      context.refresh();
      assertInstanceOf(ZitadelAccounts.class, context.getBean(InvitationAccounts.class));
      var issuer = context.getBean(SignInIssuer.class);
      assertEquals("https://first.example/realm/", issuer.value());
      assertEquals(URI.create(issuer.value()), ZitadelAccounts.apiBase("", issuer));
    }
  }

  @Test
  void anEmptyTokenLeavesProvisioningOptional() {
    try (var context = context("")) {
      context.refresh();
      assertTrue(context.getBeansOfType(InvitationAccounts.class).isEmpty());
    }
  }

  @Test
  void anAlternativeAdapterWorksWithoutZitadel() {
    try (var context = context(" ")) {
      context.registerBean(
          InvitationAccounts.class, () -> email -> InvitationAccounts.Result.INVITED);
      context.refresh();
      assertEquals(
          InvitationAccounts.Result.INVITED,
          context.getBean(InvitationAccounts.class).prepare("user@example.test"));
    }
  }

  @Test
  void explicitIssuerAndApiOverrideHavePrecedence() {
    var issuer = new SignInIssuer(" https://login.example ", "https://first.example");
    assertEquals("https://login.example", issuer.value());
    assertEquals(URI.create("https://login.example/"), ZitadelAccounts.apiBase("", issuer));
    assertEquals(
        URI.create("https://api.example/"),
        ZitadelAccounts.apiBase("https://api.example/", issuer));
  }

  @Test
  void aTokenNeedsAnOrganizationAndAnHttpsAddress() {
    var issuer = new SignInIssuer("", "https://idp.test");
    assertThrows(IllegalStateException.class, () -> new ZitadelAccounts("", issuer, "pat", " "));
    assertThrows(
        IllegalStateException.class,
        () -> new ZitadelAccounts("http://idp.test", issuer, "pat", "org"));
  }
}
