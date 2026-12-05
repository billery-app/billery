package de.billery.api.controller;

import de.billery.api.error.ErrorBody;
import de.billery.api.error.ErrorCode;
import de.billery.preferences.UserPreferences;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The user's own settings: the language of the user interface (#15) and whether the introductory
 * tour was seen (#14; SaaS reads it here, self-host and desktop through {@code /api/tour}, which
 * keeps the same setting). Self-host and desktop keep them per installation, SaaS per signed-in
 * user (it needs no {@code X-Tenant-Id}: the language belongs to the person, not to a company).
 */
@RestController
@RequestMapping("/api/preferences")
public class PreferencesController {

  private final UserPreferences preferences;

  /**
   * @param preferences where they are kept (per installation or per user)
   */
  public PreferencesController(UserPreferences preferences) {
    this.preferences = preferences;
  }

  /**
   * @return {@code {"language": "de"|"en"|null, "tourSeen": true|false}}; null while no language
   *     was chosen
   */
  @GetMapping
  public Map<String, Object> get() {
    Map<String, Object> body = new HashMap<>();
    body.put("language", preferences.language().orElse(null));
    body.put("tourSeen", preferences.tourSeen());
    return body;
  }

  /**
   * Stores what the body names: the language, the tour state, or both.
   *
   * @param body {@code {"language": "de"|"en"}} and / or {@code {"tourSeen": true|false}}
   * @return the preferences afterwards, or 400 for a language the app does not offer (or a body
   *     that names neither)
   */
  @PutMapping
  public ResponseEntity<Map<String, Object>> update(@RequestBody Map<String, Object> body) {
    Object language = body == null ? null : body.get("language");
    Object tourSeen = body == null ? null : body.get("tourSeen");
    if (language == null && !(tourSeen instanceof Boolean)
        || language != null && !UserPreferences.LANGUAGES.contains(language)) {
      return ResponseEntity.badRequest().body(ErrorBody.from(ErrorCode.LANGUAGE_UNKNOWN.with()));
    }
    if (language != null) {
      preferences.setLanguage((String) language);
    }
    if (tourSeen instanceof Boolean seen) {
      preferences.setTourSeen(seen);
    }
    return ResponseEntity.ok(get());
  }
}
