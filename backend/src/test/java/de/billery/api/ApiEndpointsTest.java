package de.billery.api;

import static org.junit.jupiter.api.Assertions.*;

import de.billery.api.controller.DesktopController;
import de.billery.api.controller.HealthController;
import de.billery.api.error.ApiException;
import de.billery.api.error.ErrorCode;
import de.billery.pdf.MissingConfigurationException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** The small API classes: error mapping, health, and the desktop shutdown guard. */
class ApiEndpointsTest {

  private final ApiExceptionHandler handler = new ApiExceptionHandler();

  @Test
  void missingConfigurationBecomes409WithTheUserFacingMessage() {
    var response =
        handler.handleMissingConfiguration(
            new MissingConfigurationException(ErrorCode.OWNER_MISSING.with()));

    assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
    assertEquals(
        "Bitte zuerst die Firmendaten (Inhaber) anlegen, bevor Dokumente erzeugt werden.",
        response.getBody().get("message"));
    assertEquals("owner.missing", response.getBody().get("code"));
  }

  @Test
  void healthReportsUp() {
    // Liveness never touches the database (HealthControllerTest covers readiness).
    var body = new HealthController(null).health().getBody();

    assertEquals("UP", body.get("status"));
    assertTrue(body.containsKey("instance"));
  }

  @Test
  void desktopShutdownIsRefusedWithoutTheLaunchToken() {
    // No DESKTOP_SHUTDOWN_TOKEN in the test environment: every request must be refused,
    // including one that sends an empty token.
    DesktopController controller = new DesktopController(null, null);

    for (String token : new String[] {null, ""}) {
      ApiException refused = assertThrows(ApiException.class, () -> controller.shutdown(token));
      assertEquals(HttpStatus.FORBIDDEN, refused.status());
      assertEquals("request.appWindowOnly", refused.userMessage().code().code());
    }
  }
}
