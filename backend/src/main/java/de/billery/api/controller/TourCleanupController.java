package de.billery.api.controller;

import de.billery.api.dto.TourCleanupRequest;
import de.billery.api.dto.TourCleanupResult;
import de.billery.service.TourCleanupService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Removes practice data created during the interactive onboarding tour when the user chooses to
 * clean up at the end. Available in every mode (self-hosted, desktop, demo and SaaS; in SaaS,
 * {@code TenantContextFilter} blocks readers on POST and isolates every query to the active
 * tenant).
 */
@RestController
@RequestMapping("/api/tour")
public class TourCleanupController {

  private final TourCleanupService cleanupService;

  /**
   * Creates the controller.
   *
   * @param cleanupService performs the GoBD-safe transactional cleanup
   */
  public TourCleanupController(TourCleanupService cleanupService) {
    this.cleanupService = cleanupService;
  }

  /**
   * Permanently deletes the requested practice records created during the tour.
   *
   * @param request the IDs selected by the user
   * @return which records were deleted
   */
  @PostMapping("/cleanup")
  public TourCleanupResult cleanup(@RequestBody(required = false) TourCleanupRequest request) {
    return cleanupService.cleanup(request);
  }
}
