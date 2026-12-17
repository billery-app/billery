package de.billery.api.controller;

import de.billery.api.dto.SearchResult;
import de.billery.api.error.ApiException;
import de.billery.api.error.RequestErrorCode;
import de.billery.repository.ArticleRepository;
import de.billery.repository.CustomerRepository;
import de.billery.repository.InvoiceListRepository;
import de.billery.repository.ServicePackageRepository;
import de.billery.repository.ServiceRepository;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/search")
public class SearchController {

  private final CustomerRepository customerRepository;
  private final ArticleRepository articleRepository;
  private final ServiceRepository serviceRepository;
  private final InvoiceListRepository invoiceList;
  private final ServicePackageRepository packageRepository;

  public SearchController(
      CustomerRepository customerRepository,
      ArticleRepository articleRepository,
      ServiceRepository serviceRepository,
      InvoiceListRepository invoiceList,
      ServicePackageRepository packageRepository) {
    this.customerRepository = customerRepository;
    this.articleRepository = articleRepository;
    this.serviceRepository = serviceRepository;
    this.invoiceList = invoiceList;
    this.packageRepository = packageRepository;
  }

  @GetMapping
  public ResponseEntity<SearchResult> search(@RequestParam("q") String query) {
    if (query == null || query.trim().isEmpty()) {
      throw ApiException.badRequest(RequestErrorCode.SEARCH_EMPTY);
    }

    List<SearchResult.SearchCustomer> customers = customerRepository.search(query);
    List<SearchResult.SearchArticle> articles = articleRepository.search(query);
    List<SearchResult.SearchService> services = serviceRepository.search(query);
    List<SearchResult.SearchPackage> packages =
        packageRepository.page(query, 0, 50).stream()
            .map(
                p ->
                    new SearchResult.SearchPackage(
                        p.id(),
                        p.name(),
                        p.description(),
                        p.lines().stream().mapToInt(l -> 1 + l.children().size()).sum()))
            .toList();
    List<SearchResult.SearchInvoice> allInvoices = invoiceList.search(query);

    List<SearchResult.SearchInvoice> invoices =
        allInvoices.stream()
            .filter(i -> de.billery.document.DocumentType.isInvoice(i.documentTypeId()))
            .toList();
    List<SearchResult.SearchInvoice> offers =
        allInvoices.stream().filter(i -> i.documentTypeId() == 2).toList();
    List<SearchResult.SearchInvoice> calculations =
        allInvoices.stream().filter(i -> i.documentTypeId() == 3).toList();

    SearchResult result =
        new SearchResult(customers, articles, services, packages, invoices, offers, calculations);

    return ResponseEntity.ok(result);
  }
}
