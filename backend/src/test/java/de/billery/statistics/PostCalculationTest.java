package de.billery.statistics;

import static de.billery.TestMoney.assertAmount;
import static de.billery.TestMoney.bd;
import static org.junit.jupiter.api.Assertions.*;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.controller.DocumentConversionController.ConvertRequest;
import de.billery.api.controller.InvoiceController;
import de.billery.api.controller.PostCalculationController;
import de.billery.api.dto.CustomerDto;
import de.billery.api.dto.InvoiceDto;
import de.billery.api.dto.InvoiceItemDto;
import de.billery.api.dto.StatusChangeRequest;
import de.billery.api.error.ApiException;
import de.billery.data.Article;
import de.billery.data.BillingSnapshot.Kind;
import de.billery.data.Invoice;
import de.billery.db.TestDatabase;
import de.billery.document.BillingRequest;
import de.billery.document.DocumentNotFoundException;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import de.billery.repository.PostCalculationRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Exercise real conversion, editing, issuance and reversal. All comparisons use net amounts. */
@TestDatabase
class PostCalculationTest {
  private final LocalDate today = LocalDate.now();
  private InvoiceController invoices;
  private PostCalculationController reports;
  private int customer;

  @BeforeEach
  void setup() {
    TestFixtures.saveDefaultTemplates(
        "[{\"type\":\"totals\",\"order\":0,\"data\":{},\"config\":{}}]");
    TestWiring.ownerRepository().save(TestFixtures.owner(false));
    customer =
        TestWiring.customerController()
            .createCustomer(
                new CustomerDto(null, "Alma", "Test", "1", "Ort", "Weg", 1, "", "", "", "", null))
            .getId();
    invoices = TestWiring.invoiceController();
    reports =
        new PostCalculationController(
            new PostCalculationService(
                new PostCalculationRepository(TestWiring.jdbcClient()),
                TestWiring.invoiceItemRepository(),
                TestWiring.articleRepository(),
                TestWiring.invoiceRepository()));
  }

  private InvoiceItemDto work(String name, int hours) {
    return TestFixtures.line(name, bd(hours), bd(50)).itemType("service").unit("Std").build();
  }

  private int plan(int type, InvoiceItemDto... lines) {
    int id =
        invoices
            .createInvoice(
                TestFixtures.invoiceDto(customer)
                    .invoiceDate(today.minusDays(1))
                    .documentTypeId(type)
                    .items(List.of(lines))
                    .build())
            .id();
    accept(id);
    return id;
  }

  private void accept(int id) {
    invoices.updateInvoiceStatus(id, new StatusChangeRequest(DocumentStatus.ACCEPTED, null, null));
  }

  private InvoiceDto convert(int id) {
    return TestWiring.conversionController().convert(id, new ConvertRequest(today, null));
  }

  private PostCalculation detail(int plan) {
    PostCalculation report = reports.detail(plan).getBody();
    assertNotNull(report);
    return report;
  }

  private Invoice issueStage(
      int id, Kind kind, List<Integer> positions, List<BillingRequest.Extra> extras) {
    return issueStageOn(today, id, kind, positions, extras);
  }

  private Invoice issueStageOn(
      LocalDate date,
      int id,
      Kind kind,
      List<Integer> positions,
      List<BillingRequest.Extra> extras) {
    var billing = TestWiring.billingService();
    Invoice draft =
        billing.create(
            id,
            new BillingRequest(
                UUID.randomUUID(),
                kind,
                date,
                null,
                date,
                null,
                kind == Kind.ADVANCE ? bd(30) : null,
                null,
                positions,
                extras,
                billing.summary(id, 0).revision()));
    return TestWiring.lifecycleService().issue(draft.getId());
  }

  @Test
  void estimateAndOfferHaveDifferentBaselinesButOnlyOneJobInTheList() {
    int estimate = plan(DocumentType.COST_CALCULATION, work("Montage", 1));
    InvoiceDto offer = convert(estimate);
    invoices.updateInvoice(
        offer.id(),
        TestFixtures.update(
            TestFixtures.invoiceDto(offer)
                .items(List.of(work("Montage", 2), work("Lieferung", 1)))
                .build()));
    accept(offer.id());
    InvoiceDto draft = convert(offer.id());
    assertEquals(204, reports.detail(estimate).getStatusCode().value());
    assertTrue(reports.page(today, today, 0, 5).items().isEmpty());
    invoices.updateInvoice(
        draft.id(),
        TestFixtures.update(
            TestFixtures.invoiceDto(draft)
                .items(List.of(work("Reinigung", 1), work("Montage", 3)))
                .build()));
    TestWiring.lifecycleService().issue(draft.id());
    invoices.archiveInvoice(draft.id());
    var report = detail(offer.id());
    assertAmount(150, report.planned(), 0);
    assertAmount(200, report.invoiced(), 0);
    assertAmount(50, report.difference(), 0);
    assertAmount(150, detail(estimate).difference(), 0);
    assertEquals(3, report.lines().size());
    assertAmount(50, report.lines().getFirst().difference(), 0);
    assertAmount(-50, report.lines().get(1).difference(), 0);
    assertNull(report.lines().getLast().position());
    assertNull(report.articleMargin());
    var page = reports.page(today, today, 0, 5);
    assertEquals(1, page.items().size());
    assertEquals(offer.id(), page.items().getFirst().planId());
    assertTrue(page.items().getFirst().lines().isEmpty());
    assertEquals("Alma Test", page.items().getFirst().customer());
    TestWiring.lifecycleService().cancel(draft.id());
    assertTrue(reports.page(today, today, 0, 5).items().isEmpty());
    assertEquals(204, reports.detail(offer.id()).getStatusCode().value());
  }

  @Test
  void partialSelectsTheRightDuplicateAndFinalReplacesAdvancesUntilCancelled() {
    int id = plan(DocumentType.OFFER, work("Arbeit", 1), work("Arbeit", 2), work("Fahrt", 1));
    var advance = issueStage(id, Kind.ADVANCE, null, null);
    assertAmount(30, detail(id).invoiced(), 0);
    assertTrue(detail(id).lines().getLast().advance());
    TestWiring.lifecycleService().recordFullPayment(advance.getId(), today);
    issueStage(id, Kind.PARTIAL, List.of(2), null);
    var interim = detail(id);
    assertFalse(interim.settled());
    assertAmount(130, interim.invoiced(), 0);
    assertNull(interim.lines().getFirst().invoicedQuantity());
    assertAmount(100, interim.lines().get(1).invoiced(), 0);
    var last =
        issueStage(
            id,
            Kind.FINAL,
            List.of(1),
            List.of(new BillingRequest.Extra("Nachtrag", bd(25), bd(19))));
    var result = detail(id);
    assertTrue(result.settled());
    assertEquals(3, result.invoiceCount());
    assertAmount(175, result.invoiced(), 0);
    assertAmount(-25, result.difference(), 0);
    assertFalse(result.lines().stream().anyMatch(PostCalculation.ComparisonLine::advance));
    assertAmount(175, reports.page(today, today, 0, 5).items().getFirst().invoiced(), 0);
    TestWiring.lifecycleService().cancel(last.getId());
    assertAmount(130, detail(id).invoiced(), 0);
    assertFalse(detail(id).settled());
  }

  @Test
  void lastIssuedStageMovesTheWholeJobBetweenPeriodsAndReversalMovesItBack() {
    LocalDate yesterday = today.minusDays(1);
    int id = plan(DocumentType.OFFER, work("A", 1), work("B", 2));
    issueStageOn(yesterday, id, Kind.PARTIAL, List.of(1), null);
    var last = issueStage(id, Kind.FINAL, List.of(2), null);
    assertTrue(reports.page(yesterday, yesterday, 0, 5).items().isEmpty());
    assertAmount(150, reports.page(today, today, 0, 5).items().getFirst().invoiced(), 0);
    TestWiring.lifecycleService().cancel(last.getId());
    assertTrue(reports.page(today, today, 0, 5).items().isEmpty());
    assertAmount(50, reports.page(yesterday, yesterday, 0, 5).items().getFirst().invoiced(), 0);
  }

  @Test
  void materialMarginUsesChangedChildQuantityWithoutCountingWorkOrNotesAsProfit() {
    int article =
        TestWiring.articleRepository()
            .save(new Article("Holz", bd(2.55), bd(4), "m", "", ""))
            .getId();
    InvoiceItemDto timber =
        TestFixtures.line("Holz", bd(2), bd(4)).itemId(article).unit("m").build();
    InvoiceItemDto note = TestFixtures.line("Info", bd(1), bd(0)).itemType("custom").build();
    var root = TestFixtures.line("Bau", bd(1), bd(100)).itemType("service");
    int id = plan(DocumentType.OFFER, root.children(List.of(timber, note)).build());
    InvoiceDto draft = convert(id);
    var changed = TestFixtures.line("Holz neu", bd(2.5), bd(4)).itemId(article).unit("m").build();
    invoices.updateInvoice(
        draft.id(),
        TestFixtures.update(
            TestFixtures.invoiceDto(draft)
                .items(List.of(root.children(List.of(changed, note)).build()))
                .build()));
    TestWiring.lifecycleService().issue(draft.id());
    PostCalculation result = detail(id);
    assertEquals(2, result.lines().size());
    assertEquals("1.1", result.lines().getLast().position());
    assertAmount(2, result.difference(), 0);
    assertAmount(6.38, result.purchase(), 0);
    assertAmount(3.62, result.articleMargin(), 0);
    assertAmount(3.62, result.lines().getLast().articleMargin(), 0);
    assertEquals(0, result.missingCosts());
    var catalog = TestWiring.articleRepository();
    Article updated = catalog.findById(article);
    updated.setPurchaseValue(bd(5));
    catalog.update(updated);
    assertAmount(-2.50, detail(id).articleMargin(), 0);
  }

  @Test
  void incompleteCostsDoNotCreateArtificialMargin() {
    int article =
        TestWiring.articleRepository().save(new Article("Holz", bd(3), bd(4), "m", "", "")).getId();
    int id =
        plan(
            DocumentType.OFFER,
            TestFixtures.line("Holz", bd(2), bd(4)).itemId(article).unit("m").build(),
            TestFixtures.line("Holz", bd(1), bd(6)).itemId(article).unit("Paket").build(),
            TestFixtures.line("Extra", bd(2), bd(7)).build());
    TestWiring.lifecycleService().issue(convert(id).id());
    var result = detail(id);
    assertAmount(2, result.lines().getFirst().articleMargin(), 0);
    assertEquals(2, result.missingCosts());
    assertNull(result.articleMargin());
    assertNull(result.purchase());
  }

  @Test
  void inclusiveDatesAndStablePagingWithTheSameCustomerAndDate() {
    int first = plan(DocumentType.OFFER, work("A", 1));
    int second = plan(DocumentType.OFFER, work("B", 2));
    TestWiring.lifecycleService().issue(convert(first).id());
    TestWiring.lifecycleService().issue(convert(second).id());
    var page = reports.page(today, today, 0, 1);
    assertEquals(second, page.items().getFirst().planId());
    assertTrue(page.hasMore());
    var next = reports.page(today, today, 1, 1);
    assertEquals(first, next.items().getFirst().planId());
    assertFalse(next.hasMore());
    assertTrue(reports.page(today.minusDays(2), today.minusDays(1), 0, 1).items().isEmpty());
    assertThrows(ApiException.class, () -> reports.page(today, today, -1, 1));
    assertThrows(ApiException.class, () -> reports.page(today, today, 0, 201));
    assertThrows(ApiException.class, () -> reports.page(today, today.minusDays(1), 0, 1));
    assertThrows(DocumentNotFoundException.class, () -> reports.detail(999_999));
  }
}
