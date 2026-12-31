package de.billery.api.controller;

import static de.billery.api.controller.GiroCodeApi.*;
import static org.junit.jupiter.api.Assertions.*;

import de.billery.DunningScenario;
import de.billery.TestWiring;
import de.billery.api.dto.InvoiceDto;
import de.billery.data.Dunning;
import de.billery.data.InvoiceTemplate;
import de.billery.data.Payment;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentType;
import de.billery.pdf.GiroCodeReader;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The live GiroCode of a dunning letter (#141): {@code GET /api/invoices/{id}/girocode} and the
 * template preview of the letter ask for what is open on the dunned invoice now (all payments and
 * reversals counted) plus the fees of this and every earlier stage, as long as the invoice itself
 * still has something open. A fully paid or cancelled invoice gets no code, fees or not. The
 * downloaded PDF of the letter keeps the amount it was issued with.
 */
@TestDatabase
class GiroCodeDunningLiveTest {

  private static final String NAME = "Muster & Söhne GmbH";
  private static final String IBAN = "DE02120300000000202051";

  private int customer;

  @BeforeEach
  void companyCustomerAndTemplates() {
    inheritingTemplates();
    customer = companyAndCustomer();
  }

  @Test
  void theLiveCodeFollowsLaterPaymentsWhileThePdfKeepsItsAmount() throws Exception {
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);
    pay(invoice.id(), "19.00");
    Dunning dunning =
        TestWiring.dunningService().create(invoice.id(), DunningScenario.request(1, "5.00"));
    String reference = invoice.invoiceNumber();
    assertTransfer(GiroCodeReader.payloadOfPdf(pdf(dunning.id())), "105.00", reference);

    pay(invoice.id(), "40.00");

    // 119 - 19 - 40 = 60 open + 5 fee; not the 105 the letter was issued with, not 60 - 5
    assertTransfer(liveCode(dunning.id()), "65.00", reference);
    assertTransfer(GiroCodeReader.payloadOfHtml(livePreview(dunning.id())), "65.00", reference);
    assertTransfer(GiroCodeReader.payloadOfPdf(pdf(dunning.id())), "105.00", reference);

    pay(invoice.id(), "60.00");

    assertNoLiveCode(live(dunning.id()), "the invoice is paid, the fee alone gets no code");
    assertEquals(
        List.of(),
        GiroCodeReader.giroImages(livePreview(dunning.id())),
        "no code in the live preview of a letter for a paid invoice");
    assertTransfer(GiroCodeReader.payloadOfPdf(pdf(dunning.id())), "105.00", reference);
  }

  @Test
  void aReversedPaymentIsOpenAgain() throws Exception {
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);
    pay(invoice.id(), "19.00");
    Dunning dunning =
        TestWiring.dunningService().create(invoice.id(), DunningScenario.request(1, "5.00"));
    Payment payment = pay(invoice.id(), "40.00");
    assertTransfer(liveCode(dunning.id()), "65.00", invoice.invoiceNumber());

    TestWiring.lifecycleService().reversePayment(invoice.id(), payment.id());

    assertTransfer(liveCode(dunning.id()), "105.00", invoice.invoiceNumber());
  }

  @Test
  void aLaterStageAddsTheFeesOfEveryEarlierStage() throws Exception {
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);
    pay(invoice.id(), "19.00");
    Dunning first =
        TestWiring.dunningService().create(invoice.id(), DunningScenario.request(1, "5.00"));
    Dunning second =
        TestWiring.dunningService().create(invoice.id(), DunningScenario.request(2, "10.00"));
    String reference = invoice.invoiceNumber();
    assertTransfer(GiroCodeReader.payloadOfPdf(pdf(second.id())), "115.00", reference);

    pay(invoice.id(), "40.00");

    // 60 open + 5 (first stage) + 10 (second stage); the first letter only knows its own fee
    assertTransfer(liveCode(second.id()), "75.00", reference);
    assertTransfer(liveCode(first.id()), "65.00", reference);
    assertTransfer(GiroCodeReader.payloadOfPdf(pdf(second.id())), "115.00", reference);
  }

  @Test
  void aCancelledInvoiceGetsNoLiveCodeDespiteItsFee() throws Exception {
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);
    pay(invoice.id(), "19.00");
    Dunning dunning =
        TestWiring.dunningService().create(invoice.id(), DunningScenario.request(1, "5.00"));

    TestWiring.invoiceController().cancelInvoice(invoice.id());

    assertNoLiveCode(live(dunning.id()), "the invoice is cancelled");
    assertEquals(
        List.of(),
        GiroCodeReader.giroImages(livePreview(dunning.id())),
        "no code in the live preview of a letter for a cancelled invoice");
    assertTransfer(
        GiroCodeReader.payloadOfPdf(pdf(dunning.id())), "105.00", invoice.invoiceNumber());
  }

  // ---- helpers ---------------------------------------------------------------------------------

  private static String liveCode(int id) throws Exception {
    return GiroCodeReader.payloadOfDataUri(live(id).path("image").asText(null));
  }

  /** The template editor's preview of the letter with its stored dunning template. */
  private static String livePreview(int id) {
    InvoiceTemplate template =
        TestWiring.templateRepository().findDefaultByDocumentTypeId(DocumentType.DUNNING);
    return TestWiring.pdfGenerator().generateTemplatePreviewHtml(template, id);
  }

  private static void assertTransfer(String payload, String amount, String reference) {
    GiroCodeReader.assertTransfer(payload, "", NAME, IBAN, amount, reference);
  }
}
