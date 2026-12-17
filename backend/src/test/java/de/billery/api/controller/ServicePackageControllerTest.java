package de.billery.api.controller;

import static de.billery.TestMoney.assertAmount;
import static org.junit.jupiter.api.Assertions.*;

import de.billery.TestWiring;
import de.billery.api.dto.ServicePackageDto;
import de.billery.api.dto.ServicePackageLineDto;
import de.billery.api.error.ApiException;
import de.billery.data.Article;
import de.billery.data.Service;
import de.billery.db.TestDatabase;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** Service packages (#143): the catalog of whole jobs the editor inserts as ordinary lines. */
@TestDatabase
class ServicePackageControllerTest {

  private int tap;
  private int labour;
  private ServicePackageController api;

  @BeforeEach
  void catalog() {
    tap =
        TestWiring.articleRepository()
            .save(
                new Article(
                    "Wasserhahn", new BigDecimal("40.00"), new BigDecimal("89.90"), "Stk", "", ""))
            .getId();
    labour =
        TestWiring.serviceRepository()
            .save(new Service("Montage", 0, "Einbau", new BigDecimal("65.00"), "Std", ""))
            .getId();
    api = TestWiring.packages();
  }

  private static ServicePackageLineDto line(
      String type, Integer id, String quantity, String price, ServicePackageLineDto... children) {
    return new ServicePackageLineDto(
        type,
        id,
        null,
        quantity == null ? null : new BigDecimal(quantity),
        price == null ? null : new BigDecimal(price),
        null,
        null,
        null,
        null,
        null,
        List.of(children));
  }

  private static ServicePackageLineDto note(String text) {
    return new ServicePackageLineDto(
        "custom", null, text, null, null, null, null, null, null, null, List.of());
  }

  private ServicePackageDto tapJob(String name) {
    return new ServicePackageDto(
        null,
        name,
        "  Komplett  ",
        List.of(
            line(
                "service",
                labour,
                "1.5",
                null,
                note("inkl. Anfahrt"),
                line("article", tap, "1", null)),
            line("article", tap, "2", "79.00")));
  }

  @Test
  void storesTheTreeAndAnswersWithTheCurrentCatalogValues() {
    ServicePackageDto stored = api.createPackage(tapJob(" Wasserhahn tauschen "));

    assertEquals("Wasserhahn tauschen", stored.name());
    assertEquals("Komplett", stored.description());
    assertEquals(2, stored.lines().size());
    ServicePackageLineDto work = stored.lines().getFirst();
    assertEquals("service", work.itemType());
    assertEquals(labour, work.itemId());
    assertEquals("Montage", work.itemName());
    assertEquals("Std", work.unit());
    assertAmount(new BigDecimal("1.5"), work.quantity(), 0);
    assertNull(work.unitPrice(), "no own price: the catalog price applies at insertion");
    assertAmount(new BigDecimal("65.00"), work.catalogPrice(), 0);
    assertEquals(
        List.of("custom", "article"), work.children().stream().map(l -> l.itemType()).toList());
    assertEquals("inkl. Anfahrt", work.children().getFirst().note());
    ServicePackageLineDto material = stored.lines().get(1);
    assertAmount(new BigDecimal("79.00"), material.unitPrice(), 0);
    assertAmount(new BigDecimal("89.90"), material.catalogPrice(), 0);
    assertTrue(material.children().isEmpty());
    assertEquals(stored, api.getPackage(stored.id()));
  }

  @Test
  void pagesAndSearchesByNameAndDescription() {
    api.createPackage(tapJob("Zaun streichen"));
    ServicePackageDto first = api.createPackage(tapJob("Anschluss legen"));

    ServicePackageController.PackagePage page = api.listPackages("", 0, 1);
    assertEquals(List.of(first.id()), page.items().stream().map(ServicePackageDto::id).toList());
    assertTrue(page.hasNext());
    assertFalse(api.listPackages("", 1, 1).hasNext());
    assertEquals(1, api.listPackages("zaun", 0, 10).items().size());
    assertEquals(2, api.listPackages("KOMPLETT", 0, 10).items().size());
    assertTrue(api.listPackages("100%", 0, 10).items().isEmpty(), "% matches literally");
    assertEquals(400, status(() -> api.listPackages("", 0, 101)));
  }

  @Test
  void anUpdateReplacesTheLinesAndADeleteLeavesTheCatalog() {
    ServicePackageDto stored = api.createPackage(tapJob("Wasserhahn tauschen"));
    ServicePackageDto changed =
        api.updatePackage(
            stored.id(),
            new ServicePackageDto(null, "Neu", null, List.of(line("article", tap, "3", null))));

    assertEquals("Neu", changed.name());
    assertNull(changed.description());
    assertEquals(1, changed.lines().size());
    assertAmount(new BigDecimal("3"), changed.lines().getFirst().quantity(), 0);

    api.deletePackage(stored.id());
    assertEquals(404, status(() -> api.getPackage(stored.id())));
    assertEquals(404, status(() -> api.deletePackage(stored.id())));
    assertEquals(404, status(() -> api.updatePackage(stored.id(), tapJob("X"))));
    assertNotNull(TestWiring.articleRepository().findById(tap), "the catalog entry stays");
  }

  @Test
  void deletingACatalogEntryRemovesItsLinesWithTheirSubLines() {
    ServicePackageDto stored = api.createPackage(tapJob("Wasserhahn tauschen"));

    TestWiring.serviceRepository().delete(labour);

    ServicePackageDto left = api.getPackage(stored.id());
    assertEquals(1, left.lines().size());
    assertEquals("article", left.lines().getFirst().itemType());
  }

  @Test
  void refusesWhatTheEditorCouldNotInsert() {
    List<ServicePackageDto> invalid =
        List.of(
            new ServicePackageDto(null, " ", null, List.of(line("article", tap, "1", null))),
            new ServicePackageDto(
                null, "x".repeat(121), null, List.of(line("article", tap, "1", null))),
            new ServicePackageDto(null, "Leer", null, List.of()),
            new ServicePackageDto(null, "Hinweis oben", null, List.of(note("n"))),
            new ServicePackageDto(
                null, "Leerer Hinweis", null, List.of(line("article", tap, "1", null, note(" ")))),
            new ServicePackageDto(
                null,
                "Zu tief",
                null,
                List.of(
                    line("article", tap, "1", null, line("article", tap, "1", null, note("n"))))),
            new ServicePackageDto(null, "Typ", null, List.of(line("equipment", tap, "1", null))),
            new ServicePackageDto(null, "Ohne Id", null, List.of(line("article", null, "1", null))),
            new ServicePackageDto(null, "Menge", null, List.of(line("article", tap, "-1", null))),
            new ServicePackageDto(
                null, "Genau", null, List.of(line("article", tap, "1.00001", null))),
            new ServicePackageDto(
                null, "Ohne Menge", null, List.of(line("article", tap, null, null))),
            new ServicePackageDto(null, "Preis", null, List.of(line("article", tap, "1", "1.001"))),
            new ServicePackageDto(null, "Negativ", null, List.of(line("article", tap, "1", "-1"))));
    for (ServicePackageDto pkg : invalid) {
      assertEquals(400, status(() -> api.createPackage(pkg)), pkg.name());
    }
    ApiException missing =
        assertThrows(
            ApiException.class,
            () ->
                api.createPackage(
                    new ServicePackageDto(
                        null, "Weg", null, List.of(line("service", labour + 999, "1", null)))));
    assertEquals(400, missing.status().value());
    assertTrue(api.listPackages("", 0, 10).items().isEmpty());
  }

  @Test
  void refusesMoreThanAHundredLines() {
    List<ServicePackageLineDto> lines =
        java.util.stream.IntStream.range(0, 101)
            .mapToObj(i -> line("article", tap, "1", null))
            .toList();
    assertEquals(
        400, status(() -> api.createPackage(new ServicePackageDto(null, "Viel", null, lines))));
  }

  private static int status(Executable call) {
    return assertThrows(ApiException.class, call).status().value();
  }
}
