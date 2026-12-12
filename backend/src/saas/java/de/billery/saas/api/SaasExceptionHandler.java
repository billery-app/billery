package de.billery.saas.api;

import de.billery.api.error.ErrorBody;
import de.billery.saas.identity.IdentityException;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps the SaaS API's refusals to JSON answers like the core's {@code ApiExceptionHandler}. */
@RestControllerAdvice
@Profile("saas")
@Order(Ordered.HIGHEST_PRECEDENCE) // before FailureExceptionHandler's catch-all
public class SaasExceptionHandler {

  @ExceptionHandler(ApiError.class)
  ResponseEntity<Map<String, Object>> apiError(ApiError e) {
    return ResponseEntity.status(e.httpStatus()).body(ErrorBody.from(e));
  }

  @ExceptionHandler(IdentityException.class)
  ResponseEntity<Map<String, Object>> identity(IdentityException e) {
    return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ErrorBody.from(e));
  }
}
