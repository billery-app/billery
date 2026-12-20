package de.billery.api.controller;

import de.billery.api.error.ApiException;
import de.billery.api.error.RequestErrorCode;
import de.billery.update.UpdateCheck;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Einstellungen → App & Hilfe → Updates of a self-hosted or desktop installation (#54): whether a
 * newer release exists, and the switch for the check ({@link UpdateCheck}). Not in SaaS.
 */
@RestController
@RequestMapping("/api/updates")
@Profile("!saas")
public class UpdateController {

  private final UpdateCheck updates;

  /**
   * @param updates the update check
   */
  public UpdateController(UpdateCheck updates) {
    this.updates = updates;
  }

  /**
   * @param refresh {@code true} for "Jetzt prüfen"
   * @return the state ({@link UpdateCheck#state(boolean)})
   */
  @GetMapping
  public Map<String, Object> updateState(
      @RequestParam(value = "refresh", defaultValue = "false") boolean refresh) {
    return updates.state(refresh);
  }

  /**
   * Switches the check on or off.
   *
   * @param body {@code {"enabled": true|false}}
   * @return the state afterwards; 409 when the operator or the build does not allow the check
   */
  @PutMapping
  public ResponseEntity<Map<String, Object>> switchUpdateCheck(
      @RequestBody Map<String, Boolean> body) {
    Boolean on = body == null ? null : body.get("enabled");
    if (on == null) {
      throw ApiException.badRequest(RequestErrorCode.SWITCH_MISSING);
    }
    if (!updates.configurable()) {
      return ResponseEntity.status(409).body(updates.state(false));
    }
    updates.setEnabled(on);
    return ResponseEntity.ok(updates.state(false));
  }
}
