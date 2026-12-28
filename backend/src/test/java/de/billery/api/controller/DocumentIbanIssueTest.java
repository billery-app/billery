package de.billery.api.controller;

import static de.billery.api.controller.DocumentIbanFixture.FOOTER;
import static de.billery.api.controller.DocumentIbanFixture.OTHER;
import static de.billery.api.controller.DocumentIbanFixture.PAYMENT;
import static de.billery.api.controller.DocumentIbanFixture.THIRD;
import static de.billery.api.controller.DocumentIbanFixture.blocks;
import static de.billery.api.controller.DocumentIbanFixture.draft;
import static de.billery.api.controller.DocumentIbanFixture.issue;
import static de.billery.api.controller.DocumentIbanFixture.ownLayout;
import static de.billery.api.controller.DocumentIbanFixture.page;
import static de.billery.api.controller.DocumentIbanFixture.pdf;
import static de.billery.api.controller.DocumentIbanFixture.profileIban;
import static de.billery.api.controller.VatAndEInvoiceTest.customer;
import static de.billery.api.controller.VatAndEInvoiceTest.item;
import static de.billery.api.controller.VatAndEInvoiceTest.saveOwner;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.DunningScenario;
import de.billery.TestFixtures;
import de.billery.TestWiring;
import de.billery.api.dto.InvoiceDto;
import de.billery.data.InvoiceTemplate;
import de.billery.db.DatabaseMigration;
import de.billery.db.TestDatabase;
import de.billery.document.DocumentStateException;
import de.billery.document.DocumentStatus;
import de.billery.document.DocumentType;
import de.billery.mail.CredentialCipher;
import de.billery.mail.MailHostPolicy;
import de.billery.mail.MailMetrics;
import de.billery.mail.MailTemplateService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The document IBAN when issuing: a payment block with text that is no valid IBAN, or several
 * payment blocks naming different ones, refuse issuing with a coded message before a number is
 * taken; the mail text and a dunning letter name the invoice's IBAN.
 */
@TestDatabase
class DocumentIbanIssueTest {

  private int customerId;

  @BeforeEach
  void fresh() {
    TestFixtures.saveDefaultTemplates(blocks("{{iban}}"));
    TestFixtures.saveDefaultTemplate(
        DocumentType.DUNNING, "Mahnung", DatabaseMigration.DUNNING_TEMPLATE_BLOCKS);
    saveOwner(false, "030 123456");
    customerId =
        TestWiring.customerController()
            .createCustomer(customer("DE123456789", "04011000-12345-67"))
            .getId();
  }

  @Test
  void anInvalidIbanRefusesIssuingWithoutUsingUpANumber() {
    InvoiceTemplate layout = ownLayout(blocks("DE89370400440532013001"));
    InvoiceDto draft = draft(customerId, layout.getId());
    int id = draft.id();

    assertRefused("invoice.ibanInvalid", id);
    layout.setBlocks(blocks("Kontonummer folgt"));
    TestWiring.templateRepository().update(layout);
    assertRefused("invoice.ibanInvalid", id);

    layout.setBlocks(blocks(OTHER));
    TestWiring.templateRepository().update(layout);
    assertEquals(firstNumber(draft), issue(id).invoiceNumber(), "no number was used up");
  }

  @Test
  void twoPaymentBlocksWithDifferentIbansRefuseIssuingWithoutUsingUpANumber() {
    InvoiceTemplate layout = ownLayout(blocks(OTHER, THIRD));
    InvoiceDto draft = draft(customerId, layout.getId());
    int id = draft.id();

    assertRefused("invoice.ibanConflict", id);

    layout.setBlocks(blocks(OTHER, OTHER));
    TestWiring.templateRepository().update(layout);
    assertEquals(firstNumber(draft), issue(id).invoiceNumber(), "no number was used up");
  }

  @Test
  void issuingThroughTheLifecycleServiceAppliesTheSameCheck() {
    int id = draft(customerId, ownLayout(blocks("DE00 1234")).getId()).id();

    DocumentStateException refused =
        assertThrows(DocumentStateException.class, () -> TestWiring.lifecycleService().issue(id));
    assertEquals("invoice.ibanInvalid", refused.userMessage().code().code());
    assertDraftUnchanged(id);
  }

  @Test
  void theMailTextNamesTheDocumentIban() {
    TestWiring.mailTemplateService()
        .save(
            Map.of(
                MailTemplateService.Kind.INVOICE.key(),
                new MailTemplateService.Template("Rechnung", "Bitte zahlen auf {{iban}}.")));
    int id = issue(draft(customerId, ownLayout(blocks(OTHER)).getId()).id()).id();
    MailMetrics metrics = new MailMetrics(new SimpleMeterRegistry());
    var sender =
        TestWiring.companyMailSender(
            CredentialCipher.withKey(new byte[32], () -> 1), new MailHostPolicy(false), metrics);

    String text = TestWiring.documentMailService(sender, () -> true, metrics).draft(id).text();

    assertTrue(text.contains("Bitte zahlen auf " + OTHER + "."), text);
  }

  @Test
  void anOfferNamesTheSameIbanOnItsPageAndInItsMail() throws Exception {
    TestWiring.mailTemplateService()
        .save(
            Map.of(
                MailTemplateService.Kind.OFFER.key(),
                new MailTemplateService.Template("Angebot", "Konto {{iban}}.")));
    int id =
        TestWiring.invoiceController()
            .createInvoice(
                TestFixtures.invoiceDto(customerId)
                    .documentTypeId(DocumentType.OFFER)
                    .invoiceDate(LocalDate.now())
                    .templateId(ownLayout(blocks(OTHER)).getId())
                    .items(List.of(item("Beratung", 1, 100, "Std", 19)))
                    .build())
            .id();
    MailMetrics metrics = new MailMetrics(new SimpleMeterRegistry());
    var sender =
        TestWiring.companyMailSender(
            CredentialCipher.withKey(new byte[32], () -> 1), new MailHostPolicy(false), metrics);

    String page = page(pdf(id));
    String text = TestWiring.documentMailService(sender, () -> true, metrics).draft(id).text();

    assertTrue(page.contains(PAYMENT + OTHER), "offer payment block:\n" + page);
    assertTrue(page.contains(FOOTER + OTHER), "offer footer:\n" + page);
    assertTrue(text.contains("Konto " + OTHER + "."), "offer mail: " + text);
  }

  @Test
  void aDunningLetterNamesTheFrozenIbanOfItsInvoice() throws Exception {
    InvoiceTemplate layout = ownLayout(blocks(OTHER));
    InvoiceDto invoice = issue(draft(customerId, layout.getId()).id());
    layout.setBlocks(blocks(THIRD));
    TestWiring.templateRepository().update(layout);
    profileIban(THIRD);

    int dunning =
        TestWiring.dunningController().create(invoice.id(), DunningScenario.request(1, null)).id();

    String page = page(pdf(dunning));
    assertTrue(page.contains(PAYMENT + OTHER), "dunning payment block:\n" + page);
    assertFalse(page.contains(THIRD), "the dunning letter names the IBAN set later:\n" + page);
  }

  /**
   * The first number of the draft's year: numbers follow the invoice date, which lies 30 days back
   * and may fall into the previous year.
   */
  private static String firstNumber(InvoiceDto draft) {
    return "RE-" + draft.invoiceDate().getYear() + "-001";
  }

  private static void assertRefused(String code, int id) {
    DocumentStateException refused = assertThrows(DocumentStateException.class, () -> issue(id));
    assertEquals(code, refused.userMessage().code().code());
    assertDraftUnchanged(id);
  }

  private static void assertDraftUnchanged(int id) {
    InvoiceDto draft = TestWiring.invoiceController().getInvoice(id).getBody();
    assertEquals(DocumentStatus.DRAFT, draft.documentStatusId(), "still a draft");
    String stored = TestWiring.invoiceRepository().findById(id).getDocumentNumber();
    assertTrue(stored == null || stored.isBlank(), "no number stored: " + stored);
  }
}
