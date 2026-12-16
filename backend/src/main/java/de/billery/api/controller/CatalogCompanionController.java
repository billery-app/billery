package de.billery.api.controller;

import de.billery.api.dto.CompanionDto;
import de.billery.api.error.ApiException;
import de.billery.api.error.RequestErrorCode;
import de.billery.repository.ItemCompanionRepository;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The reminder of a forgotten line: for the catalog items on a document, the items that usually
 * come along on the invoices ("normalerweise auch eine Anfahrt"). Counted only from {@value
 * #MIN_INVOICES} invoices with the item on, and only what at least half of them have.
 */
@RestController
public class CatalogCompanionController {

  /** Fewer invoices are no habit yet. */
  static final int MIN_INVOICES = 3;

  private static final int MAX_ITEMS = 20;
  private static final int PER_ITEM = 3;
  private static final Pattern ITEM_KEY = Pattern.compile("(article|service):(\\d{1,9})");

  private final ItemCompanionRepository counts;

  /**
   * @param counts counts the items on the invoices
   */
  public CatalogCompanionController(ItemCompanionRepository counts) {
    this.counts = counts;
  }

  /**
   * The usual companions of the asked items.
   *
   * @param keys catalog items as {@code type:id}, at most 20
   * @return per asked item at most three companions, most frequent first; 400 for a malformed or
   *     too long list
   */
  @GetMapping("/api/catalog/companions")
  public List<CompanionDto> companions(
      @RequestParam(name = "items", required = false) List<String> keys) {
    if (keys == null || keys.isEmpty()) {
      return List.of();
    }
    if (keys.size() > MAX_ITEMS) {
      throw ApiException.badRequest(RequestErrorCode.FILTER_INVALID);
    }
    Set<String> asked = new LinkedHashSet<>(keys);
    List<CompanionDto> result = new ArrayList<>();
    for (String key : asked) {
      Matcher match = ITEM_KEY.matcher(key);
      if (!match.matches()) {
        throw ApiException.badRequest(RequestErrorCode.FILTER_INVALID);
      }
      String type = match.group(1);
      int id = Integer.parseInt(match.group(2));
      long total = counts.invoicesWith(type, id);
      if (total < MIN_INVOICES) {
        continue;
      }
      for (ItemCompanionRepository.Count count : counts.companions(type, id, PER_ITEM)) {
        if (count.invoices() * 2 >= total) {
          result.add(
              new CompanionDto(key, count.itemType(), count.itemId(), count.invoices(), total));
        }
      }
    }
    return result;
  }
}
