package de.billery.api.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.api.error.ApiException;
import de.billery.api.error.ErrorBody;
import de.billery.api.error.ErrorCode;
import de.billery.api.error.RequestErrorCode;
import de.billery.feedback.DemoFeedback;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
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

  private static final ObjectMapper JSON = new ObjectMapper();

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
   * Sends a message to the operator. The attempt is counted against the limits first ({@link
   * DemoFeedback#admit(String)}), then the body is read here, at most {@link
   * DemoFeedback#MAX_BODY_BYTES}, instead of being bound by Spring: the endpoint is open to anyone,
   * so a large body must be refused before it is parsed, and no refusal may be free.
   *
   * @param request the JSON body ({@link DemoFeedback.Message}) and the source address (the limits)
   * @return 204 when delivered; 400 unreadable, empty or too long, 413 a body above the limit, 429
   *     over a limit, 502 not delivered, 404 when there is no feedback here
   * @throws IOException if the body cannot be read
   */
  @PostMapping
  public ResponseEntity<Map<String, Object>> sendFeedback(HttpServletRequest request)
      throws IOException {
    if (!feedback.enabled()) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_FEEDBACK);
    }
    // the limits first, before a byte is read: a too large or unreadable body counts as well
    if (!feedback.admit(request.getRemoteAddr())) {
      return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
          .body(ErrorBody.from(ErrorCode.FEEDBACK_LIMIT.with()));
    }
    Map<String, Object> tooLong =
        ErrorBody.from(ErrorCode.FEEDBACK_INVALID.with("max", DemoFeedback.MAX_LENGTH));
    if (request.getContentLengthLong() > DemoFeedback.MAX_BODY_BYTES) {
      return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(tooLong);
    }
    byte[] body;
    try (InputStream in = request.getInputStream()) {
      body = in.readNBytes(DemoFeedback.MAX_BODY_BYTES + 1);
    }
    if (body.length > DemoFeedback.MAX_BODY_BYTES) {
      return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).body(tooLong);
    }
    DemoFeedback.Message message;
    try {
      message = JSON.readValue(body, DemoFeedback.Message.class);
    } catch (IOException e) {
      return ResponseEntity.badRequest().body(tooLong);
    }
    return switch (feedback.deliver(message)) {
      case SENT -> ResponseEntity.noContent().build();
      case INVALID -> ResponseEntity.badRequest().body(tooLong);
      case LIMITED ->
          ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
              .body(ErrorBody.from(ErrorCode.FEEDBACK_LIMIT.with()));
      case FAILED ->
          ResponseEntity.status(HttpStatus.BAD_GATEWAY)
              .body(ErrorBody.from(ErrorCode.FEEDBACK_FAILED.with()));
    };
  }
}
