package de.billery.api.controller;

import de.billery.api.error.ErrorBody;
import de.billery.api.error.ErrorCode;
import de.billery.feedback.DemoFeedback;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The feedback form of the public demo (#60, {@link DemoFeedback}): whether it is offered, and
 * sending a message. Outside the demo, or without a configured topic, {@code GET} says {@code
 * enabled: false} and {@code POST} answers 404. Not in SaaS.
 */
@RestController
@RequestMapping("/api/demo/feedback")
@Profile("!saas")
public class DemoFeedbackController {

  private final DemoFeedback feedback;

  /**
   * @param feedback the delivery
   */
  public DemoFeedbackController(DemoFeedback feedback) {
    this.feedback = feedback;
  }

  /**
   * @return {@code {"enabled": …, "maxLength": …}}
   */
  @GetMapping
  public Map<String, Object> feedbackState() {
    return Map.of("enabled", feedback.enabled(), "maxLength", DemoFeedback.MAX_LENGTH);
  }

  /**
   * Sends a message to the operator.
   *
   * @param message the form
   * @param request for the source address (the limits)
   * @return 204 when delivered; 400 empty or too long, 429 over a limit, 502 not delivered, 404
   *     when there is no feedback here
   */
  @PostMapping
  public ResponseEntity<Map<String, Object>> sendFeedback(
      @RequestBody DemoFeedback.Message message, HttpServletRequest request) {
    if (!feedback.enabled()) {
      return ResponseEntity.notFound().build();
    }
    return switch (feedback.send(message, request.getRemoteAddr())) {
      case SENT -> ResponseEntity.noContent().build();
      case INVALID ->
          ResponseEntity.badRequest()
              .body(
                  ErrorBody.from(ErrorCode.FEEDBACK_INVALID.with("max", DemoFeedback.MAX_LENGTH)));
      case LIMITED ->
          ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
              .body(ErrorBody.from(ErrorCode.FEEDBACK_LIMIT.with()));
      case FAILED ->
          ResponseEntity.status(HttpStatus.BAD_GATEWAY)
              .body(ErrorBody.from(ErrorCode.FEEDBACK_FAILED.with()));
    };
  }
}
