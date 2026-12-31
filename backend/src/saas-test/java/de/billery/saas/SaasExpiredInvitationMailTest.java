package de.billery.saas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.mail.FakeSmtpServer;
import de.billery.saas.provisioning.DailyQuota;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The mail of an invitation renewed after expiry, with the operator's mail account pointed at the
 * fake SMTP server: it goes to the address with the role chosen now, and the invitation mail limits
 * apply to it as to any invitation (when reached, the invitation is still created and the answer
 * says why no mail went out).
 */
class SaasExpiredInvitationMailTest extends SaasApiTestBase {

  private static final String INVITE = "{\"email\":\"%s\",\"role\":\"%s\"}";

  @DynamicPropertySource
  static void mail(DynamicPropertyRegistry registry) {
    registry.add("mail.host", () -> "127.0.0.1");
    registry.add("mail.port", () -> Integer.toString(smtp.port()));
    registry.add("mail.from", () -> "billery@example.com");
    registry.add("mail.security", () -> "none");
    registry.add("billery.public-url", () -> "https://app.example.com");
  }

  private Reply invite(String token, int tenant, String email, String role) throws Exception {
    return post("/api/tenant/invitations", token, tenant, INVITE.formatted(email, role));
  }

  /** The decoded plain text of a received mail. */
  private static String text(FakeSmtpServer.Received received) throws Exception {
    MimeMessage message =
        new MimeMessage(
            Session.getInstance(new Properties()),
            new ByteArrayInputStream(received.data().getBytes(StandardCharsets.UTF_8)));
    return text(message);
  }

  private static String text(Part part) throws Exception {
    if (part.isMimeType("text/plain")) {
      return (String) part.getContent();
    }
    if (part.getContent() instanceof Multipart multipart) {
      StringBuilder text = new StringBuilder();
      for (int i = 0; i < multipart.getCount(); i++) {
        text.append(text(multipart.getBodyPart(i)));
      }
      return text.toString();
    }
    return "";
  }

  @Test
  void theRenewedInvitationIsMailedWithTheRoleChosenNow() throws Exception {
    String owner = token(idpA, "expmail-owner-1", "expmail-owner-1@example.com");
    int tenant = signUp(owner, "Mailablauf Eins GmbH");
    Reply first = invite(owner, tenant, "again@example.com", "BOOKKEEPER");
    assertEquals(201, first.status(), first.body());
    assertTrue(first.json().get("mailSent").asBoolean(), first.body());
    SaasExpiredInvitationTest.expire(tenant, "again@example.com");
    int before = smtp.received().size();

    Reply again = invite(owner, tenant, "again@example.com", "READER");
    assertEquals(201, again.status(), again.body());
    assertTrue(again.json().get("mailSent").asBoolean(), again.body());
    assertEquals("", again.json().path("mailProblemCode").asText(""), again.body());
    List<FakeSmtpServer.Received> received = smtp.received();
    assertEquals(before + 1, received.size(), "one more mail for the renewed invitation");
    FakeSmtpServer.Received mail = received.get(received.size() - 1);
    assertTrue(
        mail.recipients().stream().anyMatch(r -> r.contains("again@example.com")),
        mail.recipients().toString());
    String text = text(mail);
    assertTrue(text.contains("Rolle: Leser / Reader"), text);
    assertFalse(text.contains("Buchhaltung"), "not the expired role: " + text);
  }

  @Test
  void theMailLimitsApplyToARenewalAndTheInvitationStillStands() throws Exception {
    String owner = token(idpA, "expmail-owner-2", "expmail-owner-2@example.com");
    int tenant = signUp(owner, "Mailablauf Zwei GmbH");
    Reply first = invite(owner, tenant, "limit@example.com", "READER");
    assertEquals(201, first.status(), first.body());
    SaasExpiredInvitationTest.expire(tenant, "limit@example.com");
    // The address has had all the invitation mails it may receive in 24 hours.
    admin(
        "INSERT INTO daily_quota (quota, scope, quota_key, used) VALUES ('invitation_mail',"
            + " 'recipient', '"
            + DailyQuota.hash("limit@example.com")
            + "', 5) ON CONFLICT (quota, scope, quota_key) DO UPDATE SET used = 5");
    int before = smtp.received().size();

    Reply again = invite(owner, tenant, "limit@example.com", "BOOKKEEPER");
    assertEquals(201, again.status(), again.body());
    assertFalse(again.json().get("mailSent").asBoolean(), again.body());
    assertEquals("saas.inviteMailLimit", again.json().get("mailProblemCode").asText());
    assertEquals(
        "Das Tageslimit für Einladungsmails ist erreicht.",
        again.json().get("mailProblem").asText());
    assertEquals(before, smtp.received().size(), "no mail beyond the limit");
    var open = get("/api/tenant/invitations", owner, tenant).json();
    assertEquals(1, open.size(), open.toString());
    assertEquals("BOOKKEEPER", open.get(0).get("role").asText());
  }
}
