package de.billery.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import de.billery.TestFixtures;
import de.billery.TestMoney;
import de.billery.TestWiring;
import de.billery.api.controller.DocumentConversionController;
import de.billery.api.controller.DocumentConversionController.ConvertRequest;
import de.billery.api.controller.InvoiceController;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.api.error.ApiException;
import de.billery.db.TestDatabase;
import de.billery.repository.DocumentHistoryRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Prüfbericht F1 / F2: converting an accepted offer keeps the tax treatment and the amounts, and a
 * repeated or parallel request after a lost answer gives one draft, not two.
 */
@TestDatabase
class OfferConversionTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);
  private static final String BLOCKS =
      "[{\"id\":\"t\",\"type\":\"totals\",\"order\":0,\"data\":{},\"config\":{}}]";

  private InvoiceController invoices;
  private DocumentConversionController conversion;
  private int alma;
  private int berta;

  @BeforeEach
  void data() {
    TestFixtures.saveDefaultTemplates(BLOCKS);
    TestWiring.ownerRepository().save(TestFixtures.owner(false));
    invoices = TestWiring.invoiceController();
    conversion = TestWiring.conversionController();
    alma = customer("Alma");
    berta = customer("Berta");
  }

  private int customer(String name) {
    return TestWiring.customerController()
        .createCustomer(
            new CustomerDto(null, name, "Test", "1", "Ort", "Weg", 1, "", "", "", "", null))
        .getId();
  }

  private InvoiceDto acceptedOffer(int customer, String treatment, String reason) {
    InvoiceDto offer =
        invoices.createInvoice(
            TestFixtures.invoiceDto(customer)
                .documentTypeId(DocumentType.OFFER)
                .taxTreatment(treatment)
                .taxExemptionReason(reason)
                .workStartDate(LocalDate.of(2026, 11, 2))
                .workEndDate(LocalDate.of(2026, 11, 20))
                .items(
                    List.of(
                        TestFixtures.line("Beratung", BigDecimal.ONE, new BigDecimal("100"))
                            .build()))
                .build());
    invoices.updateInvoiceStatus(
        offer.id(), new StatusChangeRequest(DocumentStatus.SENT, null, null));
    invoices.updateInvoiceStatus(
        offer.id(), new StatusChangeRequest(DocumentStatus.ACCEPTED, null, null));
    return invoices.getInvoice(offer.id()).getBody();
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({
    "STANDARD,,119.00",
    "TAX_EXEMPT,Steuerfrei nach § 4 Nr. 21 UStG,100.00",
    "REVERSE_CHARGE,,100.00"
  })
  void theDraftKeepsTheTaxTreatmentReasonAmountsCustomerAndPeriod(
      String treatment, String reason, String gross) {
    InvoiceDto offer = acceptedOffer(berta, treatment, reason);

    InvoiceDto draft =
        conversion.convert(offer.id(), new ConvertRequest(TODAY, TODAY.plusDays(14)));

    assertEquals(DocumentType.INVOICE, draft.documentTypeId());
    assertEquals(DocumentStatus.DRAFT, draft.documentStatusId());
    assertEquals(treatment, draft.taxTreatment());
    assertEquals(
        reason == null ? "" : reason,
        draft.taxExemptionReason() == null ? "" : draft.taxExemptionReason());
    TestMoney.assertAmount(offer.grossAmount(), draft.grossAmount(), 0.001);
    TestMoney.assertAmount(new BigDecimal(gross), draft.grossAmount(), 0.001);
    assertEquals(berta, draft.customerId());
    assertEquals(LocalDate.of(2026, 11, 2), draft.workStartDate());
    assertEquals(LocalDate.of(2026, 11, 20), draft.workEndDate());
    assertEquals(TODAY, draft.invoiceDate());
    var source = TestWiring.invoiceRepository().findById(offer.id());
    assertEquals(DocumentStatus.CONVERTED, source.getDocumentStatusId());
    assertEquals(draft.id(), source.getConvertedToInvoiceId());
    long logged =
        TestWiring.historyRepository().findByInvoiceId(offer.id()).stream()
            .filter(h -> DocumentHistoryRepository.ACTION_STATUS_CHANGED.equals(h.action()))
            .filter(h -> h.notes() != null && h.notes().contains("Umgewandelt"))
            .count();
    assertEquals(1, logged, "one history entry for the conversion");
  }

  @Test
  void aRepeatedRequestAfterALostAnswerGivesTheSameDraft() {
    InvoiceDto offer = acceptedOffer(alma, "STANDARD", null);
    int before = count();

    InvoiceDto first = conversion.convert(offer.id(), new ConvertRequest(TODAY, null));
    InvoiceDto again = conversion.convert(offer.id(), new ConvertRequest(TODAY, null));

    assertEquals(first.id(), again.id());
    assertEquals(before + 1, count(), "exactly one draft");
  }

  @Test
  void parallelRequestsGiveOneDraft() throws Exception {
    InvoiceDto offer = acceptedOffer(alma, "STANDARD", null);
    int before = count();
    ExecutorService pool = Executors.newFixedThreadPool(4);
    try {
      Callable<Integer> call =
          () -> conversion.convert(offer.id(), new ConvertRequest(TODAY, null)).id();
      List<Future<Integer>> results = pool.invokeAll(List.of(call, call, call, call));
      int id = results.get(0).get();
      for (Future<Integer> r : results) {
        assertEquals(id, r.get());
      }
    } finally {
      pool.shutdownNow();
    }
    assertEquals(before + 1, count(), "exactly one draft");
  }

  @Test
  void onlyAnAcceptedOfferOrACostCalculationConverts() {
    InvoiceDto draftOffer =
        invoices.createInvoice(
            TestFixtures.invoiceDto(alma).documentTypeId(DocumentType.OFFER).build());
    assertThrows(
        DocumentStateException.class,
        () -> conversion.convert(draftOffer.id(), new ConvertRequest(TODAY, null)));

    InvoiceDto invoice = invoices.createInvoice(TestFixtures.invoiceDto(alma).build());
    assertThrows(
        DocumentStateException.class,
        () -> conversion.convert(invoice.id(), new ConvertRequest(TODAY, null)));

    assertThrows(
        DocumentNotFoundException.class,
        () -> conversion.convert(999_999, new ConvertRequest(TODAY, null)));
    assertEquals(
        400,
        assertThrows(
                ApiException.class,
                () -> conversion.convert(draftOffer.id(), new ConvertRequest(null, null)))
            .status()
            .value());
  }

  private static int count() {
    return TestWiring.invoiceRepository().findAll().size();
  }
}
