package de.billery;

import de.billery.api.error.ApiException;
import de.billery.document.DocumentNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;

/**
 * The HTTP status a controller call ends in, whether the controller returns it or throws a refusal
 * that {@code ApiExceptionHandler} answers ({@code docs/reference/error-responses.md}). Tests call
 * controllers directly, without Spring, so the exception does not become an answer by itself.
 */
public final class TestStatus {

  private TestStatus() {}

  /** A controller call. */
  @FunctionalInterface
  public interface Call {
    /**
     * @return the controller's answer
     * @throws Exception whatever the controller throws
     */
    ResponseEntity<?> run() throws Exception;
  }

  /**
   * @param call the controller call
   * @return its status: the answer's, or the refusal's
   * @throws Exception any other exception, unchanged
   */
  public static HttpStatusCode of(Call call) throws Exception {
    try {
      return call.run().getStatusCode();
    } catch (ApiException e) {
      return e.status();
    } catch (DocumentNotFoundException e) {
      return HttpStatus.NOT_FOUND;
    }
  }
}
