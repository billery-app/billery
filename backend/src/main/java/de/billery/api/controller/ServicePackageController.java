package de.billery.api.controller;

import de.billery.api.dto.ServicePackageDto;
import de.billery.api.dto.ServicePackageLineDto;
import de.billery.api.error.ApiException;
import de.billery.api.error.RequestErrorCode;
import de.billery.repository.ServicePackageRepository;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.web.bind.annotation.*;

/**
 * Service packages (#143): catalog entries that stand for a whole job and insert all their lines
 * into a document at once. The editor inserts copies, so changing or deleting a package never
 * touches a document.
 */
@RestController
@RequestMapping("/api/service-packages")
public class ServicePackageController {

  /** Lines of one package, sub-lines included. */
  static final int MAX_LINES = 100;

  private static final BigDecimal QUANTITY_LIMIT = new BigDecimal("100000000");
  private static final BigDecimal PRICE_LIMIT = new BigDecimal("100000000");

  private final ServicePackageRepository packages;

  /**
   * @param packages reads and writes the packages
   */
  public ServicePackageController(ServicePackageRepository packages) {
    this.packages = packages;
  }

  /**
   * A page of packages with their lines.
   *
   * @param items the packages in name order
   * @param hasNext whether a further page exists
   */
  public record PackagePage(List<ServicePackageDto> items, boolean hasNext) {}

  /** One page in name order, optionally filtered by name or description. */
  @GetMapping
  public PackagePage listPackages(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    if (page < 0 || page > 10_000 || size < 1 || size > 100 || q.length() > 200) {
      throw ApiException.badRequest(RequestErrorCode.PAGE_INVALID);
    }
    List<ServicePackageDto> rows = packages.page(q, page * size, size + 1);
    return new PackagePage(rows.subList(0, Math.min(rows.size(), size)), rows.size() > size);
  }

  /** One package with its lines and their current catalog values. */
  @GetMapping("/{id}")
  public ServicePackageDto getPackage(@PathVariable int id) {
    ServicePackageDto pkg = packages.find(id);
    if (pkg == null) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_PACKAGE);
    }
    return pkg;
  }

  /** Adds a package. */
  @PostMapping
  public ServicePackageDto createPackage(@RequestBody ServicePackageDto pkg) {
    requireCatalog(check(pkg));
    return packages.find(packages.create(pkg));
  }

  /** Replaces name, description and lines; documents it was inserted into stay as they are. */
  @PutMapping("/{id}")
  public ServicePackageDto updatePackage(@PathVariable int id, @RequestBody ServicePackageDto pkg) {
    CatalogRefs catalog = check(pkg);
    if (packages.find(id) == null) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_PACKAGE);
    }
    requireCatalog(catalog);
    if (!packages.update(id, pkg)) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_PACKAGE);
    }
    return packages.find(id);
  }

  /** Removes the package from the catalog. */
  @DeleteMapping("/{id}")
  public void deletePackage(@PathVariable int id) {
    if (!packages.delete(id)) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_PACKAGE);
    }
  }

  /**
   * Checks the shape of a package.
   *
   * @return the catalog entries its lines name
   */
  private static CatalogRefs check(ServicePackageDto pkg) {
    if (pkg == null
        || pkg.name() == null
        || pkg.name().isBlank()
        || pkg.name().strip().length() > 120
        || pkg.lines().isEmpty()) {
      throw ApiException.badRequest(RequestErrorCode.PACKAGE_INVALID);
    }
    Set<Integer> articles = new HashSet<>();
    Set<Integer> services = new HashSet<>();
    int count = 0;
    for (ServicePackageLineDto line : pkg.lines()) {
      checkLine(line, true, articles, services);
      count += 1 + line.children().size();
      for (ServicePackageLineDto child : line.children()) {
        checkLine(child, false, articles, services);
      }
    }
    if (count > MAX_LINES) {
      throw ApiException.badRequest(RequestErrorCode.PACKAGE_INVALID);
    }
    return new CatalogRefs(articles, services);
  }

  private void requireCatalog(CatalogRefs catalog) {
    if (!packages.catalogHas(catalog.articles(), catalog.services())) {
      throw ApiException.badRequest(RequestErrorCode.PACKAGE_CATALOG_MISSING);
    }
  }

  /**
   * A top-level line is an article or a service; a sub-line may also be a note, and has no lines of
   * its own (the editor shows one level of sub-items).
   */
  private static void checkLine(
      ServicePackageLineDto line, boolean top, Set<Integer> articles, Set<Integer> services) {
    String type = line == null || line.itemType() == null ? "" : line.itemType();
    switch (type.toLowerCase(Locale.ROOT)) {
      case "article" -> requireItem(line, articles);
      case "service" -> requireItem(line, services);
      case "custom" -> {
        if (top || line.note() == null || line.note().isBlank()) {
          throw ApiException.badRequest(RequestErrorCode.PACKAGE_INVALID);
        }
      }
      default -> throw ApiException.badRequest(RequestErrorCode.PACKAGE_INVALID);
    }
    boolean note = "custom".equalsIgnoreCase(type);
    if (!top && !line.children().isEmpty() || !note && !validQuantity(line.quantity())) {
      throw ApiException.badRequest(RequestErrorCode.PACKAGE_INVALID);
    }
    BigDecimal price = line.unitPrice();
    if (price != null
        && (price.signum() < 0
            || price.compareTo(PRICE_LIMIT) >= 0
            || price.stripTrailingZeros().scale() > 2)) {
      throw ApiException.badRequest(RequestErrorCode.PACKAGE_INVALID);
    }
  }

  private static void requireItem(ServicePackageLineDto line, Set<Integer> ids) {
    if (line.itemId() == null || line.itemId() <= 0) {
      throw ApiException.badRequest(RequestErrorCode.PACKAGE_INVALID);
    }
    ids.add(line.itemId());
  }

  private static boolean validQuantity(BigDecimal quantity) {
    return quantity != null
        && quantity.signum() >= 0
        && quantity.compareTo(QUANTITY_LIMIT) < 0
        && quantity.stripTrailingZeros().scale() <= 4;
  }

  /** The articles and services the lines of a package name. */
  private record CatalogRefs(Set<Integer> articles, Set<Integer> services) {}
}
