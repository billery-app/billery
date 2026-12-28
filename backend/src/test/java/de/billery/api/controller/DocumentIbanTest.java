package de.billery.api.controller;

import static de.billery.api.controller.DocumentIbanFixture.FOOTER;
import static de.billery.api.controller.DocumentIbanFixture.OTHER;
import static de.billery.api.controller.DocumentIbanFixture.PAYMENT;
import static de.billery.api.controller.DocumentIbanFixture.PROFILE;
import static de.billery.api.controller.DocumentIbanFixture.THIRD;
import static de.billery.api.controller.DocumentIbanFixture.blocks;
import static de.billery.api.controller.DocumentIbanFixture.ciiIbans;
import static de.billery.api.controller.DocumentIbanFixture.draft;
import static de.billery.api.controller.DocumentIbanFixture.issue;
import static de.billery.api.controller.DocumentIbanFixture.ownLayout;
import static de.billery.api.controller.DocumentIbanFixture.page;
import static de.billery.api.controller.DocumentIbanFixture.paymentIbans;
import static de.billery.api.controller.DocumentIbanFixture.pdf;
import static de.billery.api.controller.DocumentIbanFixture.profileIban;
import static de.billery.api.controller.DocumentIbanFixture.ublIbans;
import static de.billery.api.controller.VatAndEInvoiceTest.customer;
import static de.billery.api.controller.VatAndEInvoiceTest.saveOwner;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.data.Invoice;
import de.billery.data.InvoiceTemplate;
import de.billery.db.TestDatabase;
import de.billery.repository.InvoiceRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * One IBAN per document: the IBAN of the payment block in the template the document uses, else the
 * company profile's. The PDF's payment block, every {@code {{iban}}} (here the footer), the
 * attached CII and the XRechnung name the same account, frozen on issue; invoices issued before
 * stay as they are.
 */
@TestDatabase
class DocumentIbanTest {

  private int customerId;

  @BeforeEach
  void fresh() {
    TestFixtures.saveDefaultTemplates(blocks("{{iban}}"));
    saveOwner(false, "030 123456");
    customerId =
        TestWiring.customerController()
            .createCustomer(customer("DE123456789", "04011000-12345-67"))
            .getId();
  }

  @Test
  void anotherIbanInTheOwnLayoutIsTheIbanOfTheWholeDocument() throws Exception {
    int id = issue(draft(customerId, ownLayout(blocks(OTHER)).getId()).id()).id();

    assertEverywhere(id, OTHER, true);
  }

  @Test
  void anotherIbanInTheCompanyTemplateIsTheIbanOfTheWholeDocument() throws Exception {
    InvoiceTemplate company = TestWiring.templateRepository().findDefaultByDocumentTypeId(1);
    company.setBlocks(blocks(OTHER));
    TestWiring.templateRepository().update(company);
    int id = issue(draft(customerId, null).id()).id();

    assertEverywhere(id, OTHER, true);
  }

  @Test
  void spacesAndLowerCaseInTheFieldAreTheSameIban() throws Exception {
    int id =
        issue(draft(customerId, ownLayout(blocks("de89 3704 0044 0532 0130 00")).getId()).id())
            .id();

    byte[] pdf = pdf(id);
    assertEquals(List.of(OTHER), ciiIbans(pdf), "CII");
    assertEquals(List.of(OTHER), ublIbans(id), "XRechnung");
    assertTrue(page(pdf).contains(FOOTER + OTHER), "footer {{iban}}:\n" + page(pdf));
    assertEquals(List.of(OTHER), paymentIbans(page(pdf)), "payment block:\n" + page(pdf));
  }

  @Test
  void theVariableAnEmptyFieldOrNoPaymentBlockGiveTheProfileIban() throws Exception {
    int variable = issue(draft(customerId, ownLayout(blocks("{{iban}}")).getId()).id()).id();
    int empty = issue(draft(customerId, ownLayout(blocks("")).getId()).id()).id();
    int none = issue(draft(customerId, ownLayout(blocks()).getId()).id()).id();

    assertEverywhere(variable, PROFILE, true);
    assertEquals(List.of(PROFILE), ciiIbans(pdf(empty)), "empty field: CII");
    assertEquals(List.of(PROFILE), ublIbans(empty), "empty field: XRechnung");
    assertTrue(page(pdf(empty)).contains(FOOTER + PROFILE), "empty field: footer");
    assertEquals(
        List.of(PROFILE),
        paymentIbans(page(pdf(empty))),
        "empty field: payment block prints the profile IBAN:\n" + page(pdf(empty)));
    assertEverywhere(none, PROFILE, false);
  }

  /**
   * Spaces inside the braces are allowed in every placeholder: {@code {{ iban }}} is the variable
   * and gives the profile IBAN everywhere.
   */
  @Test
  void theVariableWithSpacesInsideTheBracesGivesTheProfileIban() throws Exception {
    int id = issue(draft(customerId, ownLayout(blocks("{{ iban }}")).getId()).id()).id();

    assertEverywhere(id, PROFILE, true);
  }

  @Test
  void theIbanIsFrozenOnIssueAndTheCancellationNamesIt() throws Exception {
    InvoiceTemplate layout = ownLayout(blocks(OTHER));
    int id = issue(draft(customerId, layout.getId()).id()).id();

    layout.setBlocks(blocks(THIRD));
    TestWiring.templateRepository().update(layout);
    profileIban(THIRD);

    assertEverywhere(id, OTHER, true);
    int credit = TestWiring.invoiceController().cancelInvoice(id).id();
    byte[] creditPdf = pdf(credit);
    assertEquals(List.of(OTHER), ciiIbans(creditPdf), "cancellation: CII");
    assertEquals(List.of(OTHER), ublIbans(credit), "cancellation: XRechnung");
    String creditPage = page(creditPdf);
    assertTrue(creditPage.contains(PAYMENT + OTHER), "cancellation payment block:\n" + creditPage);
    assertTrue(creditPage.contains(FOOTER + OTHER), "cancellation footer:\n" + creditPage);
  }

  /**
   * Before the fix an invoice froze the profile IBAN in its party snapshot while its page printed
   * the IBAN of the payment block. Such an invoice is never re-derived (GoBD).
   */
  @Test
  void anInvoiceIssuedBeforeTheFixStaysAsItWas() throws Exception {
    int id = issue(draft(customerId, ownLayout(blocks(OTHER)).getId()).id()).id();
    InvoiceRepository invoices = TestWiring.invoiceRepository();
    Invoice issued = invoices.findById(id);
    invoices.updatePartySnapshot(id, issued.getPartySnapshot().replace(OTHER, PROFILE));
    invoices.updateRenderedHtml(
        id, issued.getRenderedHtml().replace(FOOTER + OTHER, FOOTER + PROFILE));

    byte[] pdf = pdf(id);
    String page = page(pdf);
    assertTrue(page.contains(PAYMENT + OTHER), "payment block as printed then:\n" + page);
    assertTrue(page.contains(FOOTER + PROFILE), "footer as printed then:\n" + page);
    assertEquals(List.of(PROFILE), ciiIbans(pdf), "CII as frozen then");
    assertEquals(List.of(PROFILE), ublIbans(id), "XRechnung as frozen then");
  }

  @Test
  void anEmptyFieldAndAnEmptyProfileIbanNameNoAccountAnywhere() throws Exception {
    profileIban("");
    int id = issue(draft(customerId, ownLayout(blocks("")).getId()).id()).id();

    byte[] pdf = pdf(id);
    String page = page(pdf);
    assertEquals(List.of(), paymentIbans(page), "payment block:\n" + page);
    assertFalse(page.contains(PAYMENT), "no IBAN line:\n" + page);
    assertEquals(List.of(), ciiIbans(pdf), "CII");
    assertEquals(List.of(), ublIbans(id), "XRechnung");
  }

  /**
   * Before the fix an empty IBAN field printed no IBAN line in the payment block. Such an invoice
   * keeps its page (GoBD): its snapshot is never re-rendered.
   */
  @Test
  void anInvoiceIssuedBeforeTheFixWithAnEmptyFieldKeepsItsPageWithoutIbanLine() throws Exception {
    int id = issue(draft(customerId, ownLayout(blocks("")).getId()).id()).id();
    InvoiceRepository invoices = TestWiring.invoiceRepository();
    String then =
        invoices
            .findById(id)
            .getRenderedHtml()
            .replaceAll("<div><strong>IBAN:</strong>[^<]*</div>", "");
    invoices.updateRenderedHtml(id, then);

    byte[] pdf = pdf(id);
    String page = page(pdf);
    assertEquals(List.of(), paymentIbans(page), "payment block as printed then:\n" + page);
    assertTrue(page.contains(FOOTER + PROFILE), "footer as printed then:\n" + page);
    assertEquals(List.of(PROFILE), ciiIbans(pdf), "CII");
    assertEquals(List.of(PROFILE), ublIbans(id), "XRechnung");
  }

  /**
   * The XRechnung of a draft is refused ({@code einvoice.notIssued}); the draft's e-invoice account
   * is checked through the draft check and the draft page, which name the template's IBAN.
   */
  /**
   * A legacy invoice without any snapshot is rendered fresh on every download: its payment block
   * keeps printing the field as entered.
   */
  @Test
  void aLegacyInvoiceWithoutSnapshotsKeepsItsPage() throws Exception {
    int id = issue(draft(customerId, ownLayout(blocks(OTHER)).getId()).id()).id();
    TestWiring.invoiceRepository().updatePartySnapshot(id, null);
    TestWiring.invoiceRepository().updateRenderedHtml(id, null);

    String page = page(pdf(id));

    assertTrue(page.contains(PAYMENT + OTHER), "payment block as printed before:\n" + page);
    assertTrue(page.contains(FOOTER + PROFILE), "footer as printed before:\n" + page);
  }

  @Test
  void aTemplateIbanIsNotMissingEInvoiceDataWhenTheProfileHasNone() throws Exception {
    profileIban("");
    int id = draft(customerId, ownLayout(blocks(OTHER)).getId()).id();

    assertEquals(
        List.of(), TestWiring.invoiceController().checkXRechnung(id).get("missing"), "draft check");
    String draftPage = page(pdf(id));
    assertEquals(List.of(OTHER), paymentIbans(draftPage), "draft payment block:\n" + draftPage);
    assertTrue(draftPage.contains(FOOTER + OTHER), "draft footer {{iban}}:\n" + draftPage);
    issue(id);
    assertEquals(List.of(OTHER), ublIbans(id), "XRechnung");
    assertEquals(List.of(OTHER), ciiIbans(pdf(id)), "CII");
  }

  /**
   * The payment block (if any), the footer's {@code {{iban}}}, the CII and the XRechnung name the
   * expected IBAN, and the page names no other account.
   */
  private static void assertEverywhere(int id, String iban, boolean paymentBlock) throws Exception {
    byte[] pdf = pdf(id);
    String page = page(pdf);
    if (paymentBlock) {
      assertTrue(page.contains(PAYMENT + iban), "payment block:\n" + page);
    }
    assertTrue(page.contains(FOOTER + iban), "footer {{iban}}:\n" + page);
    for (String other : List.of(PROFILE, OTHER, THIRD)) {
      if (!other.equals(iban)) {
        assertFalse(page.contains(other), "the page also names " + other + ":\n" + page);
      }
    }
    assertEquals(List.of(iban), ciiIbans(pdf), "CII");
    assertEquals(List.of(iban), ublIbans(id), "XRechnung");
  }
}
