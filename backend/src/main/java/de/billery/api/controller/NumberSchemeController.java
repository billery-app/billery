package de.billery.api.controller;

import de.billery.numbering.NumberSchemeService;
import de.billery.numbering.NumberSchemeService.SchemeChange;
import de.billery.numbering.NumberSchemeService.TypeScheme;
import de.billery.tenant.ManagerAccess;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Einstellungen → Dokumentvorlagen → Nummernkreise (#82): per document type the prefix, the
 * structure of its numbers, whether the counter starts again every year, and the next number.
 * Reading is open to everyone who reads documents; changing is for the people who manage the
 * company ({@link ManagerAccess}: owners and administrators in SaaS).
 */
@RestController
@RequestMapping("/api/settings/number-schemes")
public class NumberSchemeController {

  private final NumberSchemeService schemes;
  private final ManagerAccess managers;

  /**
   * @param schemes reads, checks and stores the schemes
   * @param managers who may change them
   */
  public NumberSchemeController(NumberSchemeService schemes, ManagerAccess managers) {
    this.schemes = schemes;
    this.managers = managers;
  }

  /**
   * @return the scheme and the next number of every numbered document type
   */
  @GetMapping
  public List<TypeScheme> numberSchemes() {
    return schemes.schemes();
  }

  /**
   * Changes schemes; numbers handed out afterwards follow them, issued documents keep theirs.
   *
   * @param body the changes per document type (types and fields not named keep theirs)
   * @return every type afterwards; 400 with a {@code numbering.*} or {@code number.*} code when a
   *     change could give a number twice
   */
  @PutMapping
  public List<TypeScheme> changeNumberSchemes(@RequestBody List<SchemeChange> body) {
    managers.requireManager();
    return schemes.update(body == null ? List.of() : body);
  }
}
