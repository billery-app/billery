package de.billery.api.controller;

import de.billery.api.dto.CustomerItemDto;
import de.billery.api.dto.CustomerItemPageDto;
import de.billery.api.error.ApiException;
import de.billery.api.error.RequestErrorCode;
import de.billery.repository.CustomerItemRepository;
import de.billery.repository.CustomerRepository;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * What a customer was offered or billed before, for the document editor: the last price of each
 * catalog item ("zuletzt 65,00 €") and the earlier lines to take over into a new document.
 */
@RestController
public class CustomerItemsController {

  private static final int MAX_PAGE_SIZE = 200;
  private static final int MAX_PAGE = 10_000;
  private static final Pattern ITEM_KEY = Pattern.compile("(article|service):(\\d{1,9})");

  private final CustomerRepository customers;
  private final CustomerItemRepository earlierLines;

  /**
   * @param customers checks that the customer exists
   * @param items reads the customer's earlier lines
   */
  public CustomerItemsController(CustomerRepository customers, CustomerItemRepository items) {
    this.customers = customers;
    this.earlierLines = items;
  }

  /**
   * One page of the customer's earlier lines, newest document first.
   *
   * @param id the customer
   * @param q text in a line's name or description
   * @param page 0-based page number, 0 to 10 000
   * @param size lines per page, 1 to 200
   * @return the page; 404 for an unknown customer, 400 for a page outside the range
   */
  @GetMapping("/api/customers/{id}/items")
  public CustomerItemPageDto items(
      @PathVariable int id,
      @RequestParam(required = false) String q,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    requireCustomer(id);
    if (page < 0 || page > MAX_PAGE || size < 1 || size > MAX_PAGE_SIZE) {
      throw ApiException.badRequest(RequestErrorCode.PAGE_INVALID);
    }
    return new CustomerItemPageDto(
        earlierLines.findPage(id, q, page * size, size), page, size, earlierLines.count(id, q));
  }

  /**
   * The newest line of each catalog item the editor asks for (the items of its document).
   *
   * @param id the customer
   * @param keys catalog items as {@code type:id}, e.g. {@code service:7}, at most 200
   * @return at most one line per asked item; 404 for an unknown customer, 400 for a malformed or
   *     too long list
   */
  @GetMapping("/api/customers/{id}/last-prices")
  public List<CustomerItemDto> lastPrices(
      @PathVariable int id, @RequestParam(name = "items", required = false) List<String> keys) {
    requireCustomer(id);
    if (keys == null || keys.isEmpty()) {
      return List.of();
    }
    if (keys.size() > MAX_PAGE_SIZE) {
      throw ApiException.badRequest(RequestErrorCode.FILTER_INVALID);
    }
    Set<String> asked = new HashSet<>();
    Set<Integer> ids = new HashSet<>();
    for (String key : keys) {
      Matcher match = ITEM_KEY.matcher(key);
      if (!match.matches()) {
        throw ApiException.badRequest(RequestErrorCode.FILTER_INVALID);
      }
      asked.add(key);
      ids.add(Integer.parseInt(match.group(2)));
    }
    return earlierLines.lastPrices(id, ids).stream()
        .filter(line -> asked.contains(line.itemType() + ":" + line.itemId()))
        .toList();
  }

  private void requireCustomer(int id) {
    if (customers.findById(id) == null) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_CUSTOMER);
    }
  }
}
