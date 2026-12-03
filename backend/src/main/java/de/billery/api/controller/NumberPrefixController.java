package de.billery.api.controller;

import de.billery.numbering.NumberPrefixService;
import de.billery.numbering.NumberPrefixService.TypePrefix;
import de.billery.tenant.ManagerAccess;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Einstellungen → Nummernkreise (#82): the number prefix of every document type and the next number
 * it gives. Reading is open to everyone who reads documents; changing is for the people who manage
 * the company ({@link ManagerAccess}: owners and administrators in SaaS).
 */
@RestController
@RequestMapping("/api/settings/number-prefixes")
public class NumberPrefixController {

  private final NumberPrefixService prefixes;
  private final ManagerAccess managers;

  /**
   * Creates the controller.
   *
   * @param prefixes reads, checks and stores the prefixes
   * @param managers who may change them
   */
  public NumberPrefixController(NumberPrefixService prefixes, ManagerAccess managers) {
    this.prefixes = prefixes;
    this.managers = managers;
  }

  /**
   * The prefix and the next number of every numbered document type.
   *
   * @return one entry per type
   */
  @GetMapping
  public List<TypePrefix> numberPrefixes() {
    return prefixes.prefixes();
  }

  /**
   * Changes prefixes; numbers handed out afterwards use them, issued documents keep theirs.
   *
   * @param body the new prefix per document type id (types not named keep theirs)
   * @return every type afterwards
   */
  @PutMapping
  public List<TypePrefix> changeNumberPrefixes(@RequestBody Map<Integer, String> body) {
    managers.requireManager();
    return prefixes.update(body == null ? Map.of() : body);
  }
}
