package de.billery.api.controller;

import static de.billery.api.controller.GiroCodeApi.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import de.billery.DunningScenario;
import de.billery.TestWiring;
import de.billery.api.dto.InvoiceDto;
import de.billery.data.Dunning;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentType;
import de.billery.pdf.GiroCodeReader;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The GiroCode (#141) encodes the account the payment block prints ({@code DocumentIban}): a
 * literal IBAN of the layout, the company account for an empty field or {@code {{iban}}}, and the
 * frozen seller account of an issued document, also after the company or the layout changed its
 * account. The downloaded PDF and the live answer of {@code GET /api/invoices/{id}/girocode} carry
 * the same account; without a valid SEPA account in effect there is no code at all.
 */
@TestDatabase
class GiroCodeIbanTest {

  private static final String NAME = "Muster & Söhne GmbH";

  /** The company account of the fixture. */
  private static final String PROFILE = "DE02120300000000202051";

  /** A second valid German account. */
  private static final String OTHER = "DE89370400440532013000";

  private static final String OTHER_SPACED = "DE89 3704 0044 0532 0130 00";

  /** Valid check digits, but Turkey is outside the SEPA area. */
  private static final String NON_SEPA = "TR330006100519786457841326";

  /** A German account of the right shape whose check digits are wrong (mod 97 is not 1). */
  private static final String BAD_CHECKSUM = "DE03120300000000202051";

  private int customer;

  @BeforeEach
  void companyCustomerAndTemplates() {
    inheritingTemplates();
    customer = companyAndCustomer();
  }

  @Test
  void aLiteralIbanOfTheLayoutIsTheAccountOfPdfAndLiveCode() throws Exception {
    GiroCodeApi.template(DocumentType.INVOICE, OTHER_SPACED);
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);
    byte[] pdf = pdf(invoice.id());
    assertTrue(pdfText(pdf).contains(OTHER), "the payment block prints the layout's IBAN");
    assertFalse(pdfText(pdf).contains(PROFILE), "the company account is not printed");

    String printed = GiroCodeReader.payloadOfPdf(pdf);
    JsonNode answer = live(invoice.id());
    String live = GiroCodeReader.payloadOfDataUri(answer.path("image").asText(null));

    assertTransfer(printed, OTHER, "119.00", invoice.invoiceNumber());
    assertEquals(printed, live, "PDF and live answer encode the same transfer");
    assertEquals(OTHER, answer.path("iban").asText(null), "the live answer names its account");
  }

  @Test
  void anEmptyIbanFieldUsesTheCompanyAccount() throws Exception {
    GiroCodeApi.template(DocumentType.INVOICE, "");
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);
    byte[] pdf = pdf(invoice.id());
    assertTrue(pdfText(pdf).contains(PROFILE), "the payment block prints the company account");

    String printed = GiroCodeReader.payloadOfPdf(pdf);
    JsonNode answer = live(invoice.id());

    assertTransfer(printed, PROFILE, "119.00", invoice.invoiceNumber());
    assertEquals(printed, GiroCodeReader.payloadOfDataUri(answer.path("image").asText(null)));
    assertEquals(PROFILE, answer.path("iban").asText(null), "the live answer names its account");
  }

  @Test
  void anIssuedInvoiceKeepsItsAccountAfterCompanyAndLayoutChanged() throws Exception {
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);
    setIban(OTHER);
    GiroCodeApi.template(DocumentType.INVOICE, OTHER_SPACED);

    byte[] pdf = pdf(invoice.id());
    assertTrue(pdfText(pdf).contains(PROFILE), "the issued page prints its frozen account");
    assertFalse(pdfText(pdf).contains(OTHER), "the new account is not printed");
    String printed = GiroCodeReader.payloadOfPdf(pdf);
    JsonNode answer = live(invoice.id());
    String live = GiroCodeReader.payloadOfDataUri(answer.path("image").asText(null));

    assertTransfer(printed, PROFILE, "119.00", invoice.invoiceNumber());
    assertTransfer(live, PROFILE, "119.00", invoice.invoiceNumber());
    assertEquals(PROFILE, answer.path("iban").asText(null), "the live answer names its account");
  }

  @Test
  void aDunningLetterUsesTheAccountOfTheDunnedInvoice() throws Exception {
    GiroCodeApi.template(DocumentType.INVOICE, OTHER_SPACED);
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);
    pay(invoice.id(), "19.00");
    Dunning dunning =
        TestWiring.dunningService().create(invoice.id(), DunningScenario.request(1, "5.00"));

    byte[] pdf = pdf(dunning.id());
    assertTrue(pdfText(pdf).contains(OTHER), "the letter prints the invoice's account");
    String printed = GiroCodeReader.payloadOfPdf(pdf);
    JsonNode answer = live(dunning.id());
    String live = GiroCodeReader.payloadOfDataUri(answer.path("image").asText(null));

    assertTransfer(printed, OTHER, "105.00", invoice.invoiceNumber());
    assertEquals(printed, live, "nothing paid since: PDF and live answer agree");
    assertEquals(OTHER, answer.path("iban").asText(null), "the live answer names its account");
  }

  @Test
  void noCodeWhenTheAccountInEffectIsOutsideSepa() throws Exception {
    GiroCodeApi.template(DocumentType.INVOICE, NON_SEPA);
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);

    byte[] pdf = pdf(invoice.id());
    assertTrue(pdfText(pdf).contains(NON_SEPA), "the payment block prints the layout's IBAN");
    assertEquals(List.of(), GiroCodeReader.payloadsOfPdf(pdf), "no code beside a non-SEPA IBAN");
    assertNoLiveCode(live(invoice.id()), "no code for a non-SEPA IBAN in effect");
  }

  @Test
  void noCodeWhenTheIssuedAccountWasEmptyAndTheCompanyAddedOneLater() throws Exception {
    setIban("");
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);
    setIban(OTHER);

    assertEquals(List.of(), GiroCodeReader.payloadsOfPdf(pdf(invoice.id())), "the PDF");
    assertNoLiveCode(live(invoice.id()), "the issued page shows no account");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "{{iban}}"})
  void noCodeWhenTheInheritedCompanyAccountHasWrongCheckDigits(String field) throws Exception {
    GiroCodeApi.template(DocumentType.INVOICE, field);
    setIban(BAD_CHECKSUM);
    InvoiceDto invoice = DunningScenario.issuedInvoice(customer, 20);

    byte[] pdf = pdf(invoice.id());
    assertTrue(pdfText(pdf).contains(BAD_CHECKSUM), "the payment block prints the profile IBAN");
    assertEquals(List.of(), GiroCodeReader.payloadsOfPdf(pdf), "no code beside an invalid IBAN");
    assertNoLiveCode(live(invoice.id()), "no code for an IBAN with wrong check digits");
  }

  private static void assertTransfer(String payload, String iban, String amount, String ref) {
    GiroCodeReader.assertTransfer(payload, "", NAME, iban, amount, ref);
  }
}
