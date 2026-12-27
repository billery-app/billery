package de.billery.saas.provisioning;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.mail.MailException;
import de.billery.mail.MailMessage;
import de.billery.mail.MailProvider;
import de.billery.saas.identity.InvitationAccounts;
import de.billery.saas.identity.Role;
import de.billery.saas.legal.LegalDocuments;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The invitation mail: its text, what user-typed names cannot do, and the outcomes. */
class InvitationMailerTest {

  private static final InvitationService.Invitation INVITATION =
      new InvitationService.Invitation(
          UUID.randomUUID(),
          "bob@example.com",
          Role.ACCOUNTANT,
          Instant.parse("2026-11-05T10:00:00Z"),
          Instant.parse("2026-11-19T10:00:00Z"));

  @Test
  void tellsWhoInvitesToWhichCompanyWithWhichRoleWhereAndUntilWhen() {
    MailMessage mail =
        InvitationMailer.compose(
            INVITATION, "Olga AG", "Olga Owner", "https://billery.example.com", false);

    assertEquals("bob@example.com", mail.getTo());
    assertEquals("Einladung zu „Olga AG“ in Billery", mail.getSubject());
    String text = mail.getText();
    assertTrue(text.contains("Olga Owner hat Sie eingeladen"), text);
    assertTrue(text.contains("„Olga AG“"), text);
    assertTrue(text.contains("Steuerberatung"), text);
    assertFalse(text.contains("Buchhaltung / Steuerberatung"), "the old role name: " + text);
    assertTrue(text.contains("Öffnen Sie https://billery.example.com\n"), text);
    assertTrue(text.contains("mit genau dieser E-Mail-Adresse an: bob@example.com"), text);
    assertTrue(text.contains("gilt bis zum 19.11.2026"), text);
  }

  /**
   * The five role names (#168), German and English: the invited person may read either language and
   * has no language setting yet.
   */
  @ParameterizedTest
  @CsvSource({
    "OWNER, Inhaber, Owner",
    "ADMIN, Administrator, Administrator",
    "BOOKKEEPER, Buchhaltung, Bookkeeping",
    "ACCOUNTANT, Steuerberatung, Tax adviser",
    "READER, Leser, Reader"
  })
  void namesTheRoleInGermanAndEnglish(String code, String german, String english) {
    Role role = assertDoesNotThrow(() -> Role.valueOf(code), "the role " + code + " exists");
    InvitationService.Invitation invitation =
        new InvitationService.Invitation(
            UUID.randomUUID(),
            "bob@example.com",
            role,
            Instant.parse("2026-11-05T10:00:00Z"),
            Instant.parse("2026-11-19T10:00:00Z"));
    String text =
        InvitationMailer.compose(invitation, "Firma AG", "Olga Ott", "https://app.test", false)
            .getText();
    assertTrue(text.contains(german), code + " in German: " + text);
    assertTrue(text.contains(english), code + " in English: " + text);
    assertFalse(text.contains("Nur lesen"), "the old reader name: " + text);
    assertFalse(text.contains("Buchhaltung / Steuerberatung"), "the old name: " + text);
  }

  @Test
  void aCompanyNameCannotAddHeaderLinesOrTextBlocks() {
    MailMessage mail =
        InvitationMailer.compose(
            INVITATION, "Evil\r\nBcc: victim@example.com", "A\nB", "https://app.test", false);

    assertEquals("Einladung zu „Evil Bcc: victim@example.com“ in Billery", mail.getSubject());
    assertFalse(mail.getSubject().contains("\n"));
    assertTrue(mail.getText().startsWith("Hallo,\n\nA B hat Sie eingeladen"), mail.getText());
  }

  @Test
  void withoutAnInviterNameTheTextStillReads() {
    String text =
        InvitationMailer.compose(INVITATION, "X", " ", "https://app.test", false).getText();
    assertTrue(text.startsWith("Hallo,\n\nSie wurden eingeladen, dem Unternehmen „X“"), text);
  }

  @Test
  void withoutMailSettingsNothingIsSentAndTheReasonIsGiven() {
    List<MailMessage> sent = new ArrayList<>();
    MailProvider unconfigured =
        new MailProvider() {
          @Override
          public void send(MailMessage message) {
            sent.add(message);
          }

          @Override
          public boolean configured() {
            return false;
          }
        };

    InvitationMailer.Outcome outcome =
        new InvitationMailer(
                unconfigured,
                null,
                null,
                "https://app.test",
                LegalDocuments.none(),
                Optional.empty())
            .send(INVITATION, "127.0.0.1");

    assertFalse(outcome.sent());
    assertEquals("Der Mailversand ist nicht eingerichtet.", outcome.problem().text());
    assertTrue(sent.isEmpty());
  }

  @Test
  void aFailedDeliveryIsReportedNotThrown() {
    MailProvider failing =
        message -> {
          throw new MailException("Mailversand fehlgeschlagen", new IllegalStateException("535"));
        };
    InvitationMailer.Outcome outcome =
        new InvitationMailer(
                failing, null, null, "https://app.test", LegalDocuments.none(), Optional.empty())
            .deliver(InvitationMailer.compose(INVITATION, "X", "Y", "https://app.test", false));

    assertFalse(outcome.sent());
    assertEquals("Die E-Mail konnte nicht verschickt werden.", outcome.problem().text());
  }

  @Test
  void anAcceptedDeliveryIsReportedAsSent() {
    List<MailMessage> sent = new ArrayList<>();
    InvitationMailer.Outcome outcome =
        new InvitationMailer(
                sent::add, null, null, "https://app.test", LegalDocuments.none(), Optional.empty())
            .deliver(InvitationMailer.compose(INVITATION, "X", "Y", "https://app.test", false));

    assertTrue(outcome.sent());
    assertNull(outcome.problem());
    assertEquals(1, sent.size());
  }

  @Test
  void withoutThePublicAddressNoMailGoesOutEvenWithAnSmtpAccount() {
    List<MailMessage> sent = new ArrayList<>();

    InvitationMailer.Outcome outcome =
        new InvitationMailer(sent::add, null, null, " ", LegalDocuments.none(), Optional.empty())
            .send(INVITATION, "127.0.0.1");

    assertFalse(outcome.sent());
    assertEquals("Der Mailversand ist nicht eingerichtet.", outcome.problem().text());
    assertTrue(sent.isEmpty());
  }

  private static InvitationMailer mailer(List<MailMessage> sent, InvitationAccounts accounts) {
    return new InvitationMailer(
        sent::add,
        null,
        null,
        "https://app.test",
        LegalDocuments.none(),
        Optional.ofNullable(accounts));
  }

  @Test
  void aNewSignInAtTheProviderComesFirstInTheInstructions() {
    List<MailMessage> sent = new ArrayList<>();

    InvitationMailer.Outcome outcome =
        mailer(sent, email -> InvitationAccounts.Result.INVITED)
            .prepareAndDeliver(INVITATION, "X", "Y");

    assertTrue(outcome.sent());
    String text = sent.get(0).getText();
    assertTrue(text.contains("1. Sie erhalten eine zweite E-Mail vom Anmeldedienst."), text);
    assertTrue(text.contains("2. Öffnen Sie https://app.test\n"), text);
    assertTrue(text.contains("3. Melden Sie sich mit genau dieser E-Mail-Adresse an"), text);
    assertTrue(text.contains("4. Klicken Sie bei der Einladung auf „Annehmen“."), text);
  }

  @Test
  void anExistingOrNoProviderAccountKeepsTheThreeSteps() {
    assertRegularInvitation(null);
    assertRegularInvitation(email -> InvitationAccounts.Result.READY);
  }

  /** No adapter is needed for providers that manage sign-up themselves. */
  private static void assertRegularInvitation(InvitationAccounts accounts) {
    List<MailMessage> sent = new ArrayList<>();
    mailer(sent, accounts).prepareAndDeliver(INVITATION, "X", "Y");
    String text = sent.getFirst().getText();
    assertFalse(text.contains("Anmeldedienst"), text);
    assertTrue(text.contains("1. Öffnen Sie https://app.test\n"), text);
  }

  @Test
  void unavailableAccountsGetNoMailAndAnActionableReason() {
    List<MailMessage> sent = new ArrayList<>();
    InvitationMailer.Outcome outcome =
        mailer(sent, email -> InvitationAccounts.Result.UNAVAILABLE)
            .prepareAndDeliver(INVITATION, "X", "Y");
    assertFalse(outcome.sent());
    assertEquals("saas.inviteAccountUnavailable", outcome.problem().code().code());
    assertTrue(sent.isEmpty());
  }

  @Test
  void withoutASignInAtTheProviderNoMailGoesOutAndTheInviterIsTold() {
    List<MailMessage> sent = new ArrayList<>();

    InvitationMailer.Outcome outcome =
        mailer(sent, email -> InvitationAccounts.Result.FAILED)
            .prepareAndDeliver(INVITATION, "X", "Y");

    assertFalse(outcome.sent());
    assertEquals("saas.inviteAccountFailed", outcome.problem().code().code());
    assertTrue(sent.isEmpty());
  }

  @Test
  void theLogKeepsTheServersAnswerButNotTheAddress() {
    String summary =
        InvitationMailer.failureSummary(
            new MailException(
                "Mailversand fehlgeschlagen",
                new IllegalStateException(
                    "Third party error",
                    new IllegalArgumentException(
                        "550 5.1.1 <bob@example.com>: Recipient address rejected, also Eve.X@y.de"))));

    assertEquals(
        "IllegalArgumentException: 550 5.1.1 <<address>>: Recipient address rejected, also"
            + " <address>",
        summary);
  }

  @Test
  void thePublicAddressIsAPlainHttpUrl() {
    assertEquals("https://app.test", InvitationMailer.normalizeUrl(" https://app.test/ "));
    assertEquals("http://localhost:8080", InvitationMailer.normalizeUrl("http://localhost:8080"));
    assertEquals("http://127.0.0.1:8080", InvitationMailer.normalizeUrl("http://127.0.0.1:8080"));
    assertEquals("http://[::1]:8080", InvitationMailer.normalizeUrl("http://[::1]:8080"));
    assertEquals("", InvitationMailer.normalizeUrl(null));
    for (String bad :
        List.of(
            "app.test",
            "ftp://app.test",
            "http://app.test",
            "http://localhost.evil.test",
            "https://user:pw@app.test",
            "https://app.test/?a=b",
            "https://app.test/#x",
            "https://bad host")) {
      assertThrows(IllegalStateException.class, () -> InvitationMailer.normalizeUrl(bad), bad);
    }
  }
}
