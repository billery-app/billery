package de.billery.portability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.TestFixtures;
import de.billery.TestMoney;
import de.billery.TestWiring;
import de.billery.api.controller.PresetDocuments;
import de.billery.api.controller.PresetJson;
import de.billery.data.Customer;
import de.billery.data.Owner;
import de.billery.db.PresetSchema;
import de.billery.db.TestDatabase;
import de.billery.db.TestDatabaseConfig;
import de.billery.storage.LocalFileStorage;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

/**
 * The Skonto choice "none" of a customer (#142: percent 0, days empty) survives a move of the
 * company (#17, #76) and stays apart from "company default" (both empty), while the company keeps
 * its own default. Written and read through the API as the SPA does it, and checked on invoices
 * issued after the import.
 */
@TestDatabase
class CashDiscountNoneExportTest {

  @TempDir Path uploads;

  private LocalFileStorage storage;

  @BeforeEach
  void company() {
    PresetSchema.require();
    storage = new LocalFileStorage(uploads);
    TestFixtures.saveDefaultTemplates(PresetDocuments.BLOCKS);
    var owners = TestWiring.ownerRepository();
    owners.findAll().forEach(o -> owners.delete(o.getId()));
    Owner owner = TestFixtures.owner(false);
    owner.setPhone("030 123456");
    owners.save(owner);
    var ownerController = TestWiring.ownerController();
    int ownerId = ownerController.getPrimaryOwner().getBody().getId();
    ownerController.updateOwner(ownerId, PresetJson.owner(skonto("2", 10, null)));
    var customers = TestWiring.customerController();
    customers.createCustomer(
        PresetJson.customer(PresetDocuments.customer(), skonto("0", null, "Ohneskonto")));
    customers.createCustomer(
        PresetJson.customer(PresetDocuments.customer(), skonto(null, null, "Firmenskonto")));
  }

  @Test
  void noneAndTheCompanyDefaultSurviveAMove() throws Exception {
    byte[] export = CompanyArchives.export(storage);
    TestDatabaseConfig.clearData();

    TestWiring.companyImportService(storage).importCompany(new ByteArrayInputStream(export), null);

    var customers = TestWiring.customerController();
    List<Customer> imported = customers.getCustomerPage(0, 50, null, "id").getBody().items();
    assertEquals(2, imported.size(), imported.toString());
    int none = idOf(imported, "Ohneskonto");
    int company = idOf(imported, "Firmenskonto");

    JsonNode stored = PresetJson.tree(customers.getCustomer(none).getBody());
    TestMoney.assertAmount(0, PresetJson.field(stored, "cashDiscountPercent").decimalValue(), 0);
    assertTrue(PresetJson.empty(stored, "cashDiscountDays"), "none has no days: " + stored);
    JsonNode inherited = PresetJson.tree(customers.getCustomer(company).getBody());
    assertTrue(PresetJson.empty(inherited, "cashDiscountPercent"), "company default: " + inherited);
    assertTrue(PresetJson.empty(inherited, "cashDiscountDays"), "company default: " + inherited);

    String noneTerms = PresetDocuments.paymentTerms(PresetDocuments.issueInvoice(none));
    assertFalse(noneTerms.contains("#SKONTO#"), "none after the import: " + noneTerms);
    String companyTerms = PresetDocuments.paymentTerms(PresetDocuments.issueInvoice(company));
    assertTrue(
        companyTerms.contains("#SKONTO#TAGE=10#PROZENT=2.00#"),
        "the company default after the import: " + companyTerms);
  }

  private static int idOf(List<Customer> customers, String lastName) {
    return customers.stream()
        .filter(c -> lastName.equals(c.getLastName()))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no customer " + lastName + ": " + customers))
        .getId();
  }

  private static Map<String, Object> skonto(String percent, Integer days, String lastName) {
    Map<String, Object> presets = new LinkedHashMap<>();
    presets.put("cashDiscountPercent", percent == null ? null : new BigDecimal(percent));
    presets.put("cashDiscountDays", days);
    if (lastName != null) {
      presets.put("lastName", lastName);
    }
    return presets;
  }
}
