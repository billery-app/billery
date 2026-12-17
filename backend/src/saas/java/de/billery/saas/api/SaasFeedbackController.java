package de.billery.saas.api;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.billery.api.error.ApiException;
import de.billery.api.error.ErrorBody;
import de.billery.api.error.ErrorCode;
import de.billery.api.error.RequestErrorCode;
import de.billery.saas.provisioning.SaasFeedback;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Authenticated feedback in Settings → Help, available to every role in an active tenant. */
@RestController
@Profile("saas")
@RequestMapping("/api/feedback")
public class SaasFeedbackController {
  private static final int MAX_LENGTH = 2000;
  private static final int MAX_BYTES = 16 * 1024;
  private static final Set<String> FIELDS = Set.of("message", "category", "language", "reply");
  private static final Set<String> CATEGORIES = Set.of("", "idea", "problem", "question");
  private static final ObjectMapper JSON =
      new ObjectMapper()
          .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
          .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private final SaasFeedback feedback;

  /**
   * @param feedback tenant-aware delivery and abuse limits
   */
  public SaasFeedbackController(SaasFeedback feedback) {
    this.feedback = feedback;
  }

  /** No topic, credentials, quota counts or personal data reach the browser. */
  @GetMapping
  public Map<String, Object> state() {
    return Map.of("enabled", feedback.enabled(), "maxLength", MAX_LENGTH);
  }

  /** A successful response means ntfy accepted the message. There is no automatic retry. */
  @PostMapping
  public ResponseEntity<Map<String, Object>> send(HttpServletRequest request) {
    return switch (feedback.send(read(request))) {
      case SENT -> ResponseEntity.noContent().build();
      case DISABLED -> throw ApiException.notFound(RequestErrorCode.NOT_FOUND_FEEDBACK);
      case INVALID ->
          throw new ApiError(HttpStatus.CONTENT_TOO_LARGE, SaasErrorCode.FEEDBACK_TOO_LARGE.with());
      case LIMITED ->
          ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
              .header(HttpHeaders.RETRY_AFTER, "3600")
              .body(ErrorBody.from(ErrorCode.FEEDBACK_LIMIT.with()));
      case REFUSED ->
          ResponseEntity.status(HttpStatus.BAD_GATEWAY)
              .body(ErrorBody.from(ErrorCode.FEEDBACK_FAILED.with()));
      case UNAVAILABLE ->
          ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
              .header(HttpHeaders.RETRY_AFTER, "60")
              .body(ErrorBody.from(ErrorCode.FEEDBACK_FAILED.with()));
    };
  }

  /** Bound the stream even without Content-Length. Reject extra fields and non-boolean consent. */
  private static SaasFeedback.Message read(HttpServletRequest request) {
    JsonNode input;
    try {
      byte[] bytes = request.getInputStream().readNBytes(MAX_BYTES + 1);
      if (bytes.length > MAX_BYTES) {
        throw new ApiError(HttpStatus.CONTENT_TOO_LARGE, SaasErrorCode.FEEDBACK_TOO_LARGE.with());
      }
      input = JSON.readTree(bytes);
    } catch (IOException ignored) {
      throw ApiException.badRequest(RequestErrorCode.REQUEST_INVALID);
    }
    if (input == null
        || !input.isObject()
        || input.properties().stream().anyMatch(field -> !FIELDS.contains(field.getKey()))
        || input.has("reply") && !input.get("reply").isBoolean()) {
      throw ApiException.badRequest(RequestErrorCode.REQUEST_INVALID);
    }
    String message = input.path("message").textValue();
    if (message == null || message.isBlank() || message.length() > MAX_LENGTH) {
      throw new ApiError(
          HttpStatus.BAD_REQUEST, ErrorCode.FEEDBACK_INVALID.with("max", MAX_LENGTH));
    }
    String category = input.hasNonNull("category") ? input.get("category").textValue() : "";
    String language = input.has("language") ? input.get("language").textValue() : "de";
    if (category == null
        || !CATEGORIES.contains(category)
        || !("de".equals(language) || "en".equals(language))) {
      throw ApiException.badRequest(RequestErrorCode.REQUEST_INVALID);
    }
    return new SaasFeedback.Message(
        message.strip(), category, language, input.path("reply").booleanValue());
  }
}
