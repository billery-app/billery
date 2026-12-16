package de.billery.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.controller.DocumentConversionController;
import de.billery.api.controller.InvoiceController;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.api.error.BadRequestException;
import de.billery.db.TestDatabase;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Editing a sent offer: the changed content becomes the next version and the edited offer is
 * cancelled, in one step. The editor used to cancel first and create second; a failed second
 * request left a cancelled offer without a new version.
 */
@TestDatabase
class DocumentRevisionTest {

  private static final String BLOCKS =
      "[{\"id\":\"t\",\"type\":\"totals\",\"order\":0,\"data\":{},\"config\":{}}]";

  private InvoiceController invoices;
  private DocumentConversionController documents;
  private int customer;

  @BeforeEach
  void data() {
    TestFixtures.saveDefaultTemplates(BLOCKS);
    TestWiring.ownerRepository().save(TestFixtures.owner(false));
    invoices = TestWiring.invoiceController();
    documents = TestWiring.conversionController();
    customer =
        TestWiring.customerController()
            .createCustomer(new CustomerDto(null, "A", "B", "1", "O", "W", 1, "", "", "", "", null))
            .getId();
  }

  private InvoiceDto sentOffer() {
    InvoiceDto offer =
        invoices.createInvoice(
            TestFixtures.invoiceDto(customer)
                .documentTypeId(DocumentType.OFFER)
                .items(List.of(line("1")))
                .build());
    invoices.updateInvoiceStatus(
        offer.id(), new StatusChangeRequest(DocumentStatus.SENT, null, null));
    return invoices.getInvoice(offer.id()).getBody();
  }

  private static de.billery.api.dto.InvoiceItemDto line(String quantity) {
    return TestFixtures.line("Beratung", new BigDecimal(quantity), new BigDecimal("100")).build();
  }

  private InvoiceDto edited(InvoiceDto offer, String quantity) {
    return TestFixtures.invoiceDto(offer).items(List.of(line(quantity))).build();
  }

  @Test
  void theEditedContentBecomesTheNextVersionAndTheOfferIsCancelled() {
    InvoiceDto offer = sentOffer();

    InvoiceDto next = documents.revise(offer.id(), edited(offer, "2"));

    assertEquals(offer.invoiceNumber() + "/2", next.invoiceNumber());
    assertEquals(DocumentStatus.DRAFT, next.documentStatusId());
    assertEquals(DocumentType.OFFER, next.documentTypeId());
    assertEquals(0, new BigDecimal("2").compareTo(next.items().get(0).quantity()));
    assertEquals(
        DocumentStatus.CANCELLED, invoices.getInvoice(offer.id()).getBody().documentStatusId());

    // a draft version is edited in place; once sent, it gets the next number of the same group
    invoices.updateInvoiceStatus(
        next.id(), new StatusChangeRequest(DocumentStatus.SENT, null, null));
    InvoiceDto third = documents.revise(next.id(), edited(next, "3"));
    assertEquals(offer.invoiceNumber() + "/3", third.invoiceNumber());
  }

  @Test
  void aFailingNewVersionLeavesTheOfferAsItWas() {
    InvoiceDto offer = sentOffer();

    assertThrows(
        BadRequestException.class, () -> documents.revise(offer.id(), edited(offer, "0.12345")));

    assertEquals(DocumentStatus.SENT, invoices.getInvoice(offer.id()).getBody().documentStatusId());
    assertEquals(
        1,
        invoices
            .getInvoicePage(0, 50, List.of(DocumentType.OFFER), false, null, null, null)
            .getBody()
            .total(),
        "no new version");
  }

  @Test
  void aRepeatedRequestIsRefusedSoADoubleClickGivesOneVersion() {
    InvoiceDto offer = sentOffer();
    documents.revise(offer.id(), edited(offer, "2"));

    assertThrows(
        DocumentStateException.class, () -> documents.revise(offer.id(), edited(offer, "2")));
  }

  @Test
  void draftsInvoicesAndUnknownDocumentsAreRefused() {
    InvoiceDto draftOffer =
        invoices.createInvoice(
            TestFixtures.invoiceDto(customer).documentTypeId(DocumentType.OFFER).build());
    assertThrows(
        DocumentStateException.class,
        () -> documents.revise(draftOffer.id(), edited(draftOffer, "2")));

    InvoiceDto invoice = invoices.createInvoice(TestFixtures.invoiceDto(customer).build());
    assertThrows(
        DocumentStateException.class, () -> documents.revise(invoice.id(), edited(invoice, "2")));

    assertThrows(
        DocumentNotFoundException.class, () -> documents.revise(999_999, edited(draftOffer, "2")));
  }
}
