package de.billery.api.controller;

import de.billery.about.ThirdPartyLicenses;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * "Über diese Version" (#18, Einstellungen → App & Hilfe → Hilfe): the third-party components of
 * the backend and their licences, from the SBOM of this build ({@link ThirdPartyLicenses}). The
 * SPA's own components come with the SPA ({@code third-party-licenses.json}, written by its build).
 * In SaaS the list needs a sign-in like every {@code /api} endpoint, but no company or role.
 */
@RestController
public class AboutController {

  /** Read once: the SBOM is part of the build and does not change while it runs. */
  private final List<ThirdPartyLicenses.Component> components = ThirdPartyLicenses.ofThisBuild();

  /**
   * @return {@code {"components": [{name, version, licenses}]}}, sorted by name; empty in a build
   *     without an SBOM
   */
  @GetMapping("/api/about/licenses")
  public Map<String, Object> licenses() {
    return Map.of("components", components);
  }
}
