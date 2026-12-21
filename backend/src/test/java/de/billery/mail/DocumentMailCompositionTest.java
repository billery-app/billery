package de.billery.mail;

import static de.billery.TestMoney.bd;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.controller.InvoiceController;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.api.error.BadRequestException;
import de.billery.api.error.ErrorCode;
import de.billery.data.DocumentHistoryEntry;
import de.billery.data.Invoice;
import de.billery.data.MailAccount;
import de.billery.data.Owner;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentPdfService;
import de.billery.document.DocumentStateException;
import de.billery.document.DocumentStrategyRegistry;
import de.billery.repository.OwnerRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Pins the message {@link DocumentMailService} hands to the mail server: recipients, resolved
 * subject and text, the attachments with their order, names, types and bytes, and what happens to
 * the document when the message cannot be composed. Goes through the public service only, with a
 * sender that keeps the message instead of delivering it.
 */
@TestDatabase
class DocumentMailCompositionTest {

  private static final int INVOICE = 1;
  private static final int OFFER = 2;
  private static final int DRAFT = 1;
  private static final int SENT = 2;
  private static final String NUMBER = "RE-" + LocalDate.now().getYear() + "-001";

  private final List<MailMessage> sent = new ArrayList<>();
  private InvoiceController invoices;
  private MailMetrics metrics;
  private CompanyMailSender sender;
  private DocumentMailService mail;
  private int customerId;

  @BeforeEach
  void fresh() {
    TestFixtures.saveDefaultTemplates(TestFixtures.TOTALS_BLOCKS);
    saveOwner(TestFixtures.owner());
    invoices = TestWiring.invoiceController();
    customerId =
        TestWiring.customerController()
            .createCustomer(
                new CustomerDto(
                    null,
                    "Max",
                    "Müller",
                    "12345",
                    "Ort",
                    "Weg",
                    1,
                    "",
                    "max@kunde.de",
                    "",
                    "",
                    null))
            .getId();
    CredentialCipher cipher = CredentialCipher.withKey(new byte[32], () -> 1);
    MailHostPolicy policy = new MailHostPolicy(false);
    metrics = new MailMetrics(new SimpleMeterRegistry());
    sender =
        new CompanyMailSender(cipher, policy, metrics) {
          @Override
          public void send(MailAccount account, MailMessage message) {
            sent.add(message);
          }
        };
    mail = TestWiring.documentMailService(sender, () -> true, metrics);
    TestWiring.mailAccountService(cipher, policy, metrics)
        .create(
            new MailAccountService.AccountInput(
                "Rechnungen",
                "127.0.0.1",
                2525,
                "NONE",
                "",
                null,
                "rechnung@firma.de",
                "Muster",
                null));
  }

  @Test
  void theMessageCarriesRecipientsResolvedTextAndBothAttachments() throws Exception {
    int id = issued();

    mail.send(
        id,
        new DocumentMailService.Request(
            null,
            List.of(" max@kunde.de ", "eva@kunde.de", "", "max@kunde.de"),
            List.of("chef@kunde.de", "chef@kunde.de"),
            "{{unbekannt}} Rechnung {{rechnungsnummer}} ",
            "Guten Tag {{kunde}},\nBetrag {{betrag}} & Zweck {{verwendungszweck}}{{unbekannt}}\n",
            true,
            true,
            false));

    assertEquals(1, sent.size());
    MailMessage message = sent.get(0);
    assertEquals(List.of("max@kunde.de", "eva@kunde.de"), message.getToAll());
    assertEquals(List.of("chef@kunde.de"), message.getCc());
    assertEquals(List.of("rechnung@firma.de"), message.getBcc());
    assertEquals("Rechnung " + NUMBER, message.getSubject());
    assertTrue(message.getText().startsWith("Guten Tag Max Müller,\n"), message.getText());
    assertTrue(message.getText().contains("119,00"), message.getText());
    assertTrue(message.getText().endsWith(" & Zweck " + NUMBER + "\n"), message.getText());

    List<MailAttachment> attachments = message.getAttachments();
    assertEquals(
        List.of("Rechnung_" + NUMBER + ".pdf", "XRechnung_" + NUMBER + ".xml"),
        attachments.stream().map(MailAttachment::fileName).toList());
    assertEquals(
        List.of("application/pdf", "application/xml"),
        attachments.stream().map(MailAttachment::mimeType).toList());
    byte[] download =
        TestWiring.documentPdfService().pdf(TestWiring.invoiceRepository().findById(id));
    assertEquals(textOf(download), textOf(attachments.get(0).content()));
    assertArrayEquals(
        TestWiring.eInvoiceService().xrechnung(id).getBytes(StandardCharsets.UTF_8),
        attachments.get(1).content());

    assertEquals(
        "An: max@kunde.de, eva@kunde.de; Kopie: chef@kunde.de; Betreff: Rechnung "
            + NUMBER
            + "; Konto: Rechnungen <rechnung@firma.de>; Anhänge: Rechnung_"
            + NUMBER
            + ".pdf, XRechnung_"
            + NUMBER
            + ".xml; Kopie an den Absender",
        dispatches(id).get(0).notes());
  }

  @Test
  void withoutOptionsOnlyThePdfIsAttachedAndNobodyGetsACopy() {
    int id = issued();

    mail.send(
        id,
        new DocumentMailService.Request(
            null, List.of("max@kunde.de"), null, "Betreff", null, null, null, null));

    MailMessage message = sent.get(0);
    assertEquals(List.of(), message.getCc());
    assertEquals(List.of(), message.getBcc());
    assertEquals("", message.getText());
    assertEquals(
        List.of("Rechnung_" + NUMBER + ".pdf"),
        message.getAttachments().stream().map(MailAttachment::fileName).toList());
  }

  @Test
  void anInvoiceDraftKeepsItsNumberVariablesUntilItIsIssued() {
    saveTemplate("invoice");
    int id = create(INVOICE);

    DocumentMailService.Draft draft = mail.draft(id);

    assertEquals("{{rechnungsnummer}} für Max Müller", draft.subject());
    assertEquals("{{invoice_number}} / {{verwendungszweck}} / {{rechnungsnummer}}", draft.text());

    mail.send(id, request(draft.subject(), draft.text(), true, true));

    MailMessage message = sent.get(0);
    assertEquals(NUMBER + " für Max Müller", message.getSubject());
    assertEquals(NUMBER + " / " + NUMBER + " / " + NUMBER, message.getText());
    assertEquals(
        List.of("Rechnung_" + NUMBER + ".pdf", "XRechnung_" + NUMBER + ".xml"),
        message.getAttachments().stream().map(MailAttachment::fileName).toList());
  }

  @Test
  void aDraftOfferHasItsNumberInTheDialogAlready() {
    TestWiring.mailTemplateService()
        .save(
            Map.of(
                "offer",
                new MailTemplateService.Template("{{rechnungsnummer}}", "{{invoice_number}}")));
    int id = create(OFFER);
    String number = TestWiring.invoiceRepository().findById(id).getFormattedInvoiceNumber();

    DocumentMailService.Draft draft = mail.draft(id);

    assertEquals(number, draft.subject());
    assertEquals(number, draft.text());
  }

  /** The subject is checked after issuing, once the variables are filled. */
  @ParameterizedTest
  @ValueSource(strings = {"{{unbekannt}}", "Rechnung {{notizen}}"})
  void aSubjectUnusableOnceResolvedIsRefusedAfterIssuing(String subject) {
    int id = create(INVOICE);

    BadRequestException e =
        assertThrows(
            BadRequestException.class, () -> mail.send(id, request(subject, "Text", false, true)));

    assertEquals(ErrorCode.SEND_SUBJECT_EMPTY.with().text(), e.getMessage());
    assertEquals(SENT, status(id), "issuing is final");
    assertNothingWentOut(id);
  }

  @Test
  void missingXRechnungDataIsRefusedBeforeIssuing() {
    Owner owner = TestFixtures.owner();
    owner.setPhone("");
    saveOwner(owner);
    int id = create(INVOICE);

    DocumentStateException e =
        assertThrows(
            DocumentStateException.class,
            () -> mail.send(id, request("Betreff", "Text", true, true)));

    assertEquals("Für die XRechnung fehlen noch: Telefon (Firmendaten).", e.getMessage());
    assertEquals(DRAFT, status(id));
    assertNothingWentOut(id);
  }

  @Test
  void aFailingPdfStopsTheMailAndKeepsItsCause() {
    int id = issued();
    IOException checked = new IOException("disk full");
    IllegalArgumentException unchecked = new IllegalArgumentException("template broken");

    IllegalStateException wrapped =
        assertThrows(
            IllegalStateException.class,
            () -> withFailingPdf(checked).send(id, request("Betreff", "Text", false, false)));
    assertEquals("The PDF of document " + id + " failed", wrapped.getMessage());
    assertSame(checked, wrapped.getCause());

    assertSame(
        unchecked,
        assertThrows(
            IllegalArgumentException.class,
            () -> withFailingPdf(unchecked).send(id, request("Betreff", "Text", false, false))));
    assertNothingWentOut(id);
  }

  // ---- helpers ----

  private DocumentMailService withFailingPdf(Exception failure) {
    DocumentPdfService pdfs =
        new DocumentPdfService(TestWiring.pdfGenerator(), TestWiring.eInvoiceService()) {
          @Override
          public byte[] pdf(Invoice invoice) throws Exception {
            throw failure;
          }
        };
    return new DocumentMailService(
        TestWiring.invoiceRepository(),
        TestWiring.customerRepository(),
        TestWiring.mailAccountRepository(),
        TestWiring.mailTemplateService(),
        TestWiring.pdfGenerator(),
        pdfs,
        TestWiring.eInvoiceService(),
        TestWiring.lifecycleService(),
        TestWiring.historyRepository(),
        new DocumentStrategyRegistry(),
        TestWiring.documentFileNames(),
        sender,
        () -> true,
        metrics,
        TestWiring.transactions());
  }

  private static DocumentMailService.Request request(
      String subject, String text, boolean xrechnung, boolean issue) {
    return new DocumentMailService.Request(
        null, List.of("max@kunde.de"), List.of(), subject, text, xrechnung, false, issue);
  }

  private static void saveTemplate(String kind) {
    TestWiring.mailTemplateService()
        .save(
            Map.of(
                kind,
                new MailTemplateService.Template(
                    "{{ rechnungsnummer }} für {{kunde}}",
                    "{{invoice_number }} / {{  verwendungszweck}} / {{rechnungsnummer}}")));
  }

  private void assertNothingWentOut(int id) {
    assertTrue(sent.isEmpty(), "no mail");
    assertTrue(dispatches(id).isEmpty(), "no dispatch in the history");
  }

  private List<DocumentHistoryEntry> dispatches(int id) {
    return invoices.getHistory(id).stream().filter(h -> "MAIL_SENT".equals(h.action())).toList();
  }

  private int status(int id) {
    return invoices.getInvoice(id).getBody().documentStatusId();
  }

  private int create(int type) {
    return invoices
        .createInvoice(
            TestFixtures.invoiceDto(customerId)
                .documentTypeId(type)
                .notes("Zeile 1\nZeile 2")
                .items(List.of(TestFixtures.line("Position", bd(1), bd(100)).build()))
                .build())
        .id();
  }

  private int issued() {
    int id = create(INVOICE);
    invoices.updateInvoiceStatus(id, new StatusChangeRequest(SENT, null, null));
    return id;
  }

  private static String textOf(byte[] pdf) throws IOException {
    try (PDDocument document = Loader.loadPDF(pdf)) {
      return new PDFTextStripper().getText(document);
    }
  }

  private static void saveOwner(Owner owner) {
    OwnerRepository owners = TestWiring.ownerRepository();
    owners.findAll().forEach(o -> owners.delete(o.getId()));
    owners.save(owner);
  }
}
