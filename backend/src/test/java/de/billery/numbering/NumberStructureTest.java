package de.billery.numbering;

import static de.billery.TestMoney.bd;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.data.TestDatabase;
import de.billery.service.BadRequestException;
import de.billery.service.DocumentNumberService;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Own number structures (#82, step 2): any pattern with one counter, a counter per year or for
 * good, a next number that only goes up, and never a number twice, whatever the user changes.
 */
@TestDatabase
class NumberStructureTest {

  private static final int YEAR = LocalDate.now().getYear();

  private NumberSchemeService schemes;
  private DocumentNumberService numbers;

  @BeforeEach
  void fresh() {
    schemes = TestWiring.numberSchemeService();
    numbers = TestWiring.documentNumberService();
    TestFixtures.saveDefaultTemplates(TestFixtures.TOTALS_BLOCKS);
    TestWiring.ownerRepository().save(TestFixtures.owner());
  }

  private static NumberSchemeService.SchemeChange invoices(
      String pattern, Boolean yearly, Integer next) {
    return new NumberSchemeService.SchemeChange(1, null, pattern, yearly, next);
  }

  private String reserve(LocalDate date) {
    return TestWiring.transactions().execute(status -> numbers.reserve(1, date).number());
  }

  private static String code(Runnable call) {
    return assertThrows(BadRequestException.class, call::run).userMessage().code().code();
  }

  @Test
  void withoutAChangeEverythingStaysAsBefore() {
    NumberSchemeService.TypeScheme invoice = schemes.schemes().get(0);
    assertEquals(NumberPattern.DEFAULT, invoice.pattern());
    assertEquals(true, invoice.yearly());
    assertEquals("RE-" + YEAR + "-001", reserve(LocalDate.now()));
  }

  @Test
  void aFreeStructureWithANextNumberContinuesAnOldScheme() {
    schemes.update(List.of(invoices("{jahr}-{nr:4}", true, 816)));

    assertEquals(YEAR + "-0816", schemes.schemes().get(0).nextNumber());
    assertEquals(YEAR + "-0816", reserve(LocalDate.now()));
    assertEquals(YEAR + "-0817", reserve(LocalDate.now()));
  }

  @Test
  void aCounterForGoodRunsOnAcrossYears() {
    schemes.update(List.of(invoices("RG{nr:5}", false, null)));

    assertEquals("RG00001", reserve(LocalDate.of(2026, 12, 31)));
    assertEquals("RG00002", reserve(LocalDate.of(2027, 1, 1)), "no new start in January");
  }

  @Test
  void switchingToACounterForGoodContinuesFromThisYearsNumbers() {
    reserve(LocalDate.now());
    reserve(LocalDate.now());

    schemes.update(List.of(invoices(null, false, null)));

    assertEquals("RE-" + YEAR + "-003", reserve(LocalDate.now()));
  }

  @Test
  void refusesWhatCouldGiveANumberTwice() {
    reserve(LocalDate.now()); // RE-YEAR-001 handed out (the lock row exists from here on)
    assertEquals(
        "numbering.yearlyNeedsYear",
        code(() -> schemes.update(List.of(invoices("R{nr}", true, null)))));
    assertEquals(
        "numbering.nextLower", code(() -> schemes.update(List.of(invoices(null, null, 1)))));
    assertEquals(
        "numbering.patternInvalid",
        code(() -> schemes.update(List.of(invoices("{präfix}/{nr}", null, null)))));
    assertEquals(
        "numbering.sameStructure",
        code(
            () ->
                schemes.update(
                    List.of(
                        invoices("{jahr}-{nr}", null, null),
                        new NumberSchemeService.SchemeChange(
                            2, null, "{jahr}-{nr}", true, null)))));
    assertEquals(NumberPattern.DEFAULT, schemes.schemes().get(0).pattern(), "nothing stored");
  }

  @Test
  void refusesAStructureThatWouldRepeatANumberADocumentCarries() {
    int customer = TestWiring.customerRepository().save(TestFixtures.customer()).getId();
    var line = TestFixtures.line("Beratung", bd(1), bd(10)).build();
    int offer =
        TestWiring.invoiceController()
            .createInvoice(
                TestFixtures.invoiceDto(customer).documentTypeId(2).items(List.of(line)).build())
            .id();
    String offerNumber = TestWiring.invoiceRepository().findById(offer).getDocumentNumber();

    // the offer carries AN-YEAR-001; invoices numbered AN-YEAR-… from 1 would repeat it
    assertEquals(
        "numbering.numberTaken",
        code(() -> schemes.update(List.of(invoices("AN-{jahr}-{nr}", true, null)))));
    assertEquals("AN-" + YEAR + "-001", offerNumber);
  }

  @Test
  void handingOutSkipsANumberThatIsTakenAnyway() {
    schemes.update(List.of(invoices("R{jahr2}-{nr}", true, null)));
    // a number the next reservation would give, carried by a document from elsewhere (an import)
    TestWiring.jdbcClient()
        .sql("UPDATE document_number_series SET last_number = 0 WHERE document_type_id = 1")
        .update();
    int customer = TestWiring.customerRepository().save(TestFixtures.customer()).getId();
    var line = TestFixtures.line("Beratung", bd(1), bd(10)).build();
    int offer =
        TestWiring.invoiceController()
            .createInvoice(
                TestFixtures.invoiceDto(customer).documentTypeId(2).items(List.of(line)).build())
            .id();
    String taken = "R" + (YEAR % 100) + "-1";
    TestWiring.jdbcClient()
        .sql("UPDATE invoice SET document_number = :number WHERE id = :id")
        .param("number", taken)
        .param("id", offer)
        .update();

    assertEquals("R" + (YEAR % 100) + "-2", reserve(LocalDate.now()), "R..-1 is skipped");
  }

  @Test
  void theListSortsByTheOrderNumbersWereGivenNotByTheirText() {
    schemes.update(List.of(invoices("R{nr}", false, 9)));
    int customer = TestWiring.customerRepository().save(TestFixtures.customer()).getId();
    var controller = TestWiring.invoiceController();
    var line = TestFixtures.line("Beratung", bd(1), bd(10)).build();
    for (int i = 0; i < 2; i++) {
      int draft =
          controller
              .createInvoice(TestFixtures.invoiceDto(customer).items(List.of(line)).build())
              .id();
      TestWiring.lifecycleService().issue(draft);
    }

    var page = controller.getInvoicePage(0, 10, List.of(1), false, null, null, null).getBody();

    assertEquals(List.of("R10", "R9"), page.items().stream().map(d -> d.invoiceNumber()).toList());
  }
}
