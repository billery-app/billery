package de.billery.document;

import static de.billery.TestMoney.assertAmount;
import static de.billery.TestMoney.bd;
import static org.junit.jupiter.api.Assertions.*;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.controller.InvoiceController;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.data.BillingSnapshot.Kind;
import de.billery.data.Invoice;
import de.billery.db.TestDatabase;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Job-level invariants, including writes through the existing document API. */
@TestDatabase
class BillingServiceTest {
  private final LocalDate today = LocalDate.now();
  private int offer;
  private BillingService billing;
  private InvoiceLifecycleService life;
  private InvoiceController invoices;

  @BeforeEach
  void setUp() {
    TestFixtures.saveDefaultTemplates(
        "[{\"type\":\"totals\",\"order\":0,\"data\":{},\"config\":{}}]");
    TestWiring.ownerRepository().save(TestFixtures.owner(false));
    int customer =
        TestWiring.customerController()
            .createCustomer(
                new CustomerDto(null, "Alma", "Test", "1", "Ort", "Weg", 1, "", "", "", "", null))
            .getId();
    invoices = TestWiring.invoiceController();
    billing = TestWiring.billingService();
    life = TestWiring.lifecycleService();
    offer =
        invoices
            .createInvoice(
                TestFixtures.invoiceDto(customer)
                    .documentTypeId(DocumentType.OFFER)
                    .items(
                        List.of(
                            TestFixtures.line("Montage", BigDecimal.ONE, bd(100)).build(),
                            TestFixtures.line("Anfahrt", BigDecimal.ONE, bd(20)).build()))
                    .build())
            .id();
    invoices.updateInvoiceStatus(
        offer, new StatusChangeRequest(DocumentStatus.ACCEPTED, null, null));
  }

  private BillingRequest request(
      Kind kind,
      BigDecimal amount,
      BigDecimal percent,
      List<Integer> positions,
      List<BillingRequest.Extra> extras) {
    return new BillingRequest(
        UUID.randomUUID(),
        kind,
        today,
        today.plusDays(14),
        today,
        null,
        amount,
        percent,
        positions,
        extras,
        billing.summary(offer, 0).revision());
  }

  private Invoice stage(Kind kind, BigDecimal amount, List<Integer> positions) {
    return billing.create(offer, request(kind, amount, null, positions, null));
  }

  @Test
  void retryAndConcurrentCreationReturnOnlyOneDraft() throws Exception {
    var request = request(Kind.ADVANCE, null, bd(25), null, null);
    try (var pool = Executors.newFixedThreadPool(2)) {
      Callable<Invoice> create = () -> billing.create(offer, request);
      var first = pool.submit(create);
      var second = pool.submit(create);
      Invoice draft = first.get();
      assertEquals(draft.getId(), second.get().getId());
      assertAmount(30, draft.getTotalPrice(), 0);
      assertTrue(draft.getDocumentNumber().isEmpty());
      assertThrows(DocumentStateException.class, () -> stage(Kind.ADVANCE, bd(10), null));
      life.issue(draft.getId());
      assertEquals(draft.getId(), create.call().getId());
      assertEquals(1, billing.summary(offer, 0).total());
    }
  }

  @Test
  void partialPaymentBlocksSettlementAndFinalLocksAdvanceUntilReversal() {
    int first = life.issue(stage(Kind.ADVANCE, bd(30), null).getId()).getId();
    var payment = life.recordPayment(first, today, bd(10), "", "", "");
    assertThrows(DocumentStateException.class, () -> stage(Kind.FINAL, null, null));
    life.recordFullPayment(first, today);
    var second = life.issue(stage(Kind.ADVANCE, bd(20), null).getId());
    life.recordFullPayment(second.getId(), today);
    var draft = stage(Kind.FINAL, null, null);
    assertThrows(DocumentStateException.class, () -> life.reversePayment(first, payment.id()));
    assertThrows(DocumentStateException.class, () -> life.cancel(first));
    var settlement = life.issue(draft.getId());
    assertAmount(83.30, life.grossAmount(settlement), 0);
    assertTrue(settlement.getRenderedHtml().contains(second.getDocumentNumber()));
    assertThrows(DocumentStateException.class, () -> stage(Kind.FINAL, null, null));
    assertThrows(
        DocumentStateException.class,
        () -> life.recordPayment(settlement.getId(), today, bd(90), "", "", ""));
    var stats = TestWiring.statisticsService().generateStatistics(today, today);
    assertAmount(120, stats.getTotalRevenue(), 0);
    assertAmount(142.80, stats.getTotalGross(), 0);
    var credit = life.cancel(settlement.getId());
    assertAmount(83.30, life.grossAmount(credit), 0);
    life.reversePayment(first, payment.id());
    assertThrows(DocumentStateException.class, () -> stage(Kind.FINAL, null, null));
    life.recordFullPayment(first, today);
    assertNotEquals(settlement.getId(), stage(Kind.FINAL, null, null).getId());
  }

  @Test
  void separatelyBilledWorkIsExcludedEvenIfUnpaidAndExtrasAreTaxed() {
    var partial = life.issue(stage(Kind.PARTIAL, null, List.of(2)).getId());
    assertAmount(23.80, life.grossAmount(partial), 0);
    assertThrows(DocumentStateException.class, () -> stage(Kind.PARTIAL, null, List.of(2)));
    assertThrows(DocumentStateException.class, () -> stage(Kind.ADVANCE, bd(101), null));
    var advance = life.issue(stage(Kind.ADVANCE, bd(10), null).getId());
    life.recordFullPayment(advance.getId(), today);
    var last =
        billing.create(
            offer,
            request(
                Kind.FINAL,
                null,
                null,
                null,
                List.of(new BillingRequest.Extra("Buch", bd(10), bd(7)))));
    assertAmount(117.80, life.grossAmount(last), 0);
    assertEquals(
        List.of("Montage", "Buch"),
        TestWiring.invoiceItemRepository().findByInvoiceId(last.getId()).stream()
            .map(i -> i.getItemName())
            .toList());
    life.deleteDraft(last.getId());
    life.cancel(advance.getId());
    assertThrows(DocumentStateException.class, () -> stage(Kind.FINAL, null, null));
    life.reversePayment(
        advance.getId(),
        TestWiring.paymentRepository().findByInvoiceId(advance.getId()).getFirst().id());
    life.cancel(partial.getId());
    assertAmount(120, billing.summary(offer, 0).remainingNet(), 0);
  }

  @Test
  void existingRoutesCannotOverwriteTheOfferOrAlterAStage() {
    var draft = stage(Kind.ADVANCE, bd(10), null);
    var docs = TestWiring.documentService();
    assertThrows(
        DocumentStateException.class,
        () ->
            docs.updateDocument(
                offer, TestFixtures.update(TestFixtures.blankInvoiceDto().build())));
    assertThrows(
        DocumentStateException.class,
        () ->
            docs.updateDocument(
                draft.getId(), TestFixtures.update(TestFixtures.blankInvoiceDto().build())));
    assertThrows(
        DocumentStateException.class,
        () ->
            invoices.updateInvoiceStatus(
                offer, new StatusChangeRequest(DocumentStatus.CONVERTED, null, null)));
    assertThrows(
        DocumentStateException.class,
        () -> docs.cloneDocument(draft.getId(), java.util.Map.of("invoiceDate", today.toString())));
    life.deleteDraft(draft.getId());
    assertEquals(0, billing.summary(offer, 0).total());
  }

  @Test
  void roundedAdvancesAreSubtractedAtTheirOriginalTaxAndFullPrepaymentHasNoNewPayment() {
    for (int i = 0; i < 2; i++) {
      var advance = life.issue(stage(Kind.ADVANCE, bd(0.03), null).getId());
      life.recordFullPayment(advance.getId(), today);
    }
    var last = stage(Kind.FINAL, null, null);
    assertAmount(142.72, life.grossAmount(last), 0);
    life.deleteDraft(last.getId());
    assertThrows(DocumentStateException.class, () -> stage(Kind.ADVANCE, bd(119.94), null));
  }

  @Test
  void staleFinalCannotSilentlyDropAnInterveningPayment() {
    BillingRequest old = request(Kind.FINAL, null, null, null, null);
    Invoice advance = life.issue(stage(Kind.ADVANCE, bd(50), null).getId());
    life.recordFullPayment(advance.getId(), today);
    assertThrows(DocumentStateException.class, () -> billing.create(offer, old));
    assertAmount(83.30, life.grossAmount(stage(Kind.FINAL, null, null)), 0);
  }

  @Test
  void advanceIncludesChildItemsAndSplitsTheAmountByRate() {
    Invoice original = TestWiring.invoiceRepository().findById(offer);
    offer =
        invoices
            .createInvoice(
                TestFixtures.invoiceDto(original.getCustomerId())
                    .documentTypeId(DocumentType.OFFER)
                    .items(
                        List.of(
                            TestFixtures.line("Montage", BigDecimal.ONE, bd(100))
                                .taxRate(bd(19))
                                .children(
                                    List.of(
                                        TestFixtures.line("Buch", BigDecimal.ONE, bd(20))
                                            .taxRate(bd(7))
                                            .build()))
                                .build()))
                    .build())
            .id();
    invoices.updateInvoiceStatus(
        offer, new StatusChangeRequest(DocumentStatus.ACCEPTED, null, null));
    Invoice first = life.issue(stage(Kind.ADVANCE, bd(60), null).getId());
    assertAmount(70.20, life.grossAmount(first), 0);
    life.recordFullPayment(first.getId(), today);
    Invoice last = life.issue(stage(Kind.FINAL, null, null).getId());
    assertAmount(70.20, life.grossAmount(last), 0);
    assertEquals(2, last.getBilling().advances().size());
    assertTrue(last.getRenderedHtml().contains("<strong>Restbetrag</strong>"));
  }

  @Test
  void fullyPaidJobCanCloseExactlyOnce() {
    var advance = life.issue(stage(Kind.ADVANCE, bd(120), null).getId());
    life.recordFullPayment(advance.getId(), today);
    var last = life.issue(stage(Kind.FINAL, null, null).getId());
    assertEquals(DocumentStatus.PAID, last.getDocumentStatusId());
    assertAmount(0, life.paidAmount(last.getId()), 0);
    assertTrue(billing.summary(offer, 0).closed());
  }
}
