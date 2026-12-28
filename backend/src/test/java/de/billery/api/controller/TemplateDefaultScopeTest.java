package de.billery.api.controller;

import static org.junit.jupiter.api.Assertions.*;

import de.billery.TestWiring;
import de.billery.api.dto.InvoiceTemplateDto;
import de.billery.api.error.ApiException;
import de.billery.data.InvoiceTemplate;
import de.billery.db.TestDatabase;
import de.billery.repository.InvoiceTemplateRepository;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Only a company template can be the default of its document type (#186): {@code set-default} and
 * {@code POST /api/templates} refuse a document-specific template with a coded 4xx and leave the
 * current company default unchanged.
 */
@TestDatabase
class TemplateDefaultScopeTest {

  private static final String BLOCKS =
      "[{\"id\":\"t\",\"type\":\"header\",\"order\":0,"
          + "\"data\":{\"companyName\":\"X\"},\"config\":{\"layout\":\"logo-left\"}}]";

  /** The name of the error code the refusal carries. */
  private static final String SCOPE_CODE = "TEMPLATE_DEFAULT_SCOPE";

  private static InvoiceTemplateController controller;
  private static InvoiceTemplateRepository templates;

  @BeforeAll
  static void setup() {
    controller = TestWiring.templateController();
    templates = TestWiring.templateRepository();
  }

  private static InvoiceTemplate seed(String name, boolean isDefault, boolean documentSpecific) {
    InvoiceTemplate template = new InvoiceTemplate();
    template.setName(name);
    template.setDocumentTypeId(1);
    template.setBlocks(BLOCKS);
    template.setDefault(isDefault);
    template.setDocumentSpecific(documentSpecific);
    return templates.save(template);
  }

  private static void assertScopeRefusal(ApiException refusal) {
    int status = refusal.status().value();
    assertTrue(status >= 400 && status < 500, "a 4xx refusal, got " + status);
    assertNotNull(refusal.userMessage(), "the refusal carries a coded message");
    assertEquals(
        SCOPE_CODE,
        ((Enum<?>) refusal.userMessage().code()).name(),
        "the refusal names why: only a company template can be the default");
  }

  @Test
  void setDefaultOnACompanyTemplateMovesTheDefault() {
    InvoiceTemplate current = seed("Firma Standard", true, false);
    InvoiceTemplate other = seed("Firma Klassisch", false, false);

    assertEquals(200, controller.markAsDefault(other.getId()).getStatusCode().value());

    assertEquals(other.getId(), templates.findDefaultByDocumentTypeId(1).getId());
    assertFalse(templates.findById(current.getId()).isDefault());
  }

  @Test
  void setDefaultOnADocumentSpecificTemplateIsRefusedAndKeepsTheCompanyDefault() {
    InvoiceTemplate current = seed("Firma Standard", true, false);
    InvoiceTemplate layout = seed("[doc #9] Firma Standard", false, true);

    ApiException refusal =
        assertThrows(ApiException.class, () -> controller.markAsDefault(layout.getId()));

    assertScopeRefusal(refusal);
    assertTrue(templates.findById(current.getId()).isDefault(), "the company default stays");
    assertFalse(templates.findById(layout.getId()).isDefault(), "the layout does not become it");
    assertEquals(current.getId(), templates.findDefaultByDocumentTypeId(1).getId());
  }

  @Test
  void creatingADocumentSpecificDefaultIsRefusedAndKeepsTheCompanyDefault() {
    InvoiceTemplate current = seed("Firma Standard", true, false);
    int before = templates.findAllIncludingDocumentSpecific().size();
    InvoiceTemplateDto both =
        new InvoiceTemplateDto(
            null,
            "Beleg-Layout",
            1,
            null,
            "",
            null,
            null,
            true,
            10,
            10,
            10,
            10,
            null,
            null,
            BLOCKS,
            true);

    ApiException refusal = assertThrows(ApiException.class, () -> controller.createTemplate(both));

    assertScopeRefusal(refusal);
    assertTrue(templates.findById(current.getId()).isDefault(), "the company default stays");
    assertEquals(current.getId(), templates.findDefaultByDocumentTypeId(1).getId());
    assertEquals(before, templates.findAllIncludingDocumentSpecific().size(), "nothing is stored");
  }
}
