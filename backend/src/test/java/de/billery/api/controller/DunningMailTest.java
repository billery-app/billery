package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.DunningScenario;
import de.billery.TestWiring;
import de.billery.api.dto.DunningDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.data.DocumentHistoryEntry;
import de.billery.data.TestDatabase;
import de.billery.mail.CompanyMailSender;
import de.billery.mail.CredentialCipher;
import de.billery.mail.FakeSmtpServer;
import de.billery.mail.MailHostPolicy;
import de.billery.mail.MailMetrics;
import de.billery.service.BadRequestException;
import de.billery.service.DocumentMailService;
import de.billery.service.MailAccountService;
import de.billery.service.MailTemplateService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Mailing a dunning letter (#70) through the ordinary send path against a fake SMTP server: the
 * stage's own mail template, the frozen letter as attachment named after the invoice, no XRechnung,
 * and the dispatch in the history of the letter and of the invoice.
 */
@TestDatabase
class DunningMailTest {

  private static final byte[] KEY = new byte[32];

  private DocumentMailService mail;
  private DunningController dunnings;
  private FakeSmtpServer server;
  private int customerId;

  @BeforeEach
  void fresh() throws Exception {
    customerId = DunningScenario.setUp("max@kunde.de");
    dunnings = TestWiring.dunningController();
    server = new FakeSmtpServer();
    CredentialCipher cipher = CredentialCipher.withKey(KEY, () -> 1);
    MailHostPolicy policy = new MailHostPolicy(false);
    MailMetrics metrics = new MailMetrics(new SimpleMeterRegistry());
    CompanyMailSender sender = TestWiring.companyMailSender(cipher, policy, metrics);
    mail = TestWiring.documentMailService(sender, () -> true, metrics);
    TestWiring.mailAccountService(cipher, policy, metrics)
        .create(
            new MailAccountService.AccountInput(
                "Rechnungen",
                "127.0.0.1",
                server.port(),
                "NONE",
                "",
                null,
                "rechnung@firma.de",
                "Muster & Partner",
                null));
  }

  @AfterEach
  void stop() throws Exception {
    server.close();
  }

  @Test
  void aReminderGoesOutWithItsOwnTextAndIsRecordedOnTheInvoiceToo() {
    InvoiceDto invoice = DunningScenario.issuedInvoice(customerId, 20);
    DunningDto reminder = dunnings.create(invoice.id(), DunningScenario.request(0, "2.50"));

    DocumentMailService.Draft draft = mail.draft(reminder.id());
    assertEquals("Zahlungserinnerung zur Rechnung " + invoice.invoiceNumber(), draft.subject());
    assertTrue(draft.text().contains("119,00 €"), draft.text());
    assertFalse(draft.text().contains("{{"), draft.text());
    assertFalse(draft.needsIssue());
    assertFalse(draft.xrechnungPossible());
    String pdf = "Zahlungserinnerung_" + invoice.invoiceNumber() + "_" + LocalDate.now() + ".pdf";
    assertEquals(pdf, draft.attachmentName());

    mail.send(
        reminder.id(),
        new DocumentMailService.Request(
            null,
            List.of("max@kunde.de"),
            List.of(),
            draft.subject(),
            draft.text(),
            false,
            false,
            false));

    assertTrue(server.received().get(0).data().contains(pdf), "the letter is attached");
    assertEquals("MAIL_SENT", last(reminder.id()).action());
    DocumentHistoryEntry onInvoice = last(invoice.id());
    assertEquals("DUNNING_SENT", onInvoice.action());
    assertTrue(onInvoice.notes().contains(pdf), onInvoice.notes());
    assertNotNull(dunnings.list(invoice.id()).get(0).lastSentAt(), "shown as sent");
  }

  @Test
  void eachStageHasItsOwnEditableTemplateAndNoXRechnung() {
    TestWiring.mailTemplateService()
        .save(
            Map.of(
                "dunning_2",
                new MailTemplateService.Template(
                    "Letzte Mahnung {{bezug_rechnungsnummer}}", "Bitte {{mahnbetrag}} zahlen.")));
    InvoiceDto invoice = DunningScenario.issuedInvoice(customerId, 20);
    DunningDto second = dunnings.create(invoice.id(), DunningScenario.request(2, "10.00"));

    DocumentMailService.Draft draft = mail.draft(second.id());

    assertEquals("Letzte Mahnung " + invoice.invoiceNumber(), draft.subject());
    assertEquals("Bitte 129,00 € zahlen.", draft.text());
    assertThrows(
        BadRequestException.class,
        () ->
            mail.send(
                second.id(),
                new DocumentMailService.Request(
                    null, List.of("max@kunde.de"), List.of(), "S", "T", true, false, false)));
    assertTrue(server.received().isEmpty());
  }

  private static DocumentHistoryEntry last(int id) {
    List<DocumentHistoryEntry> history = TestWiring.historyRepository().findByInvoiceId(id);
    return history.get(history.size() - 1);
  }
}
