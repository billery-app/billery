package de.billery.api.controller;

import de.billery.api.dto.DatevShareLinkCreated;
import de.billery.api.dto.DatevShareLinkDto;
import de.billery.api.dto.DatevShareLinkRequest;
import de.billery.datev.DatevShareLinkService;
import de.billery.tenant.ManagerAccess;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The company's share links for the tax adviser (#73), under Settings → Steuerberater (DATEV). A
 * link releases all bookkeeping data of its period, so only the people who manage the company
 * ({@link ManagerAccess}) see, create and revoke them. The adviser uses a link through {@link
 * DatevSharedExportController}.
 */
@RestController
@RequestMapping("/api/settings/datev/links")
public class DatevLinkController {

  private final DatevShareLinkService links;
  private final ManagerAccess managers;

  /**
   * @param links the links
   * @param managers who may manage them
   */
  public DatevLinkController(DatevShareLinkService links, ManagerAccess managers) {
    this.links = links;
    this.managers = managers;
  }

  /**
   * @return the links that are neither revoked nor expired, without their secrets
   */
  @GetMapping
  public List<DatevShareLinkDto> list() {
    managers.requireManager();
    return links.list();
  }

  /**
   * Creates a link.
   *
   * @param request validity (1 to 90 days, default 14), period, PIN or not
   * @return the link with token and PIN, shown this once; 400 for a validity or period out of range
   */
  @PostMapping
  public DatevShareLinkCreated create(@RequestBody DatevShareLinkRequest request) {
    managers.requireManager();
    return links.create(request);
  }

  /**
   * Revokes a link; it stops working at once.
   *
   * @param id the link
   * @return 204
   */
  @DeleteMapping("/{id}")
  public ResponseEntity<Void> revoke(@PathVariable int id) {
    managers.requireManager();
    links.revoke(id);
    return ResponseEntity.noContent().build();
  }
}
