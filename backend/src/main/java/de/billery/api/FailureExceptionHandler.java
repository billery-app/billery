package de.billery.api;

import de.billery.api.error.ErrorBody;
import de.billery.api.error.ErrorCode;
import de.billery.api.error.MessageCode;
import de.billery.api.error.RequestErrorCode;
import de.billery.api.error.UserMessage;
import de.billery.db.DatabaseException;
import de.billery.storage.StorageException;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;
import java.util.HexFormat;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Failures, as opposed to refused requests ({@link ApiExceptionHandler}), and the last resort for
 * everything no other handler takes. Every answer carries a code; the status says whose problem it
 * is ({@code docs/reference/error-responses.md}):
 *
 * <ul>
 *   <li>Spring's own refusals (unreadable body, wrong method, unknown path) keep their 4xx status;
 *   <li>a database that cannot be reached: 503 with {@code Retry-After}; any other database error:
 *       500;
 *   <li>the file storage refused: 502, could not be reached: 503;
 *   <li>anything else is a fault of the application: 500 with a reference that is also in the log,
 *       so a user's report can be matched to the stack trace.
 * </ul>
 *
 * <p>Consulted after every other advice, so its catch-all never shadows a specific handler.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class FailureExceptionHandler extends ResponseEntityExceptionHandler {

  private static final Logger LOG = Logger.getLogger(FailureExceptionHandler.class.getName());
  private static final SecureRandom RANDOM = new SecureRandom();

  /** Seconds after which a client may try again when a dependency is unavailable. */
  static final String RETRY_SECONDS = "30";

  /**
   * A database operation failed (already logged with its cause by the repository).
   *
   * @param e the failure
   * @return 503 when the database cannot be reached, otherwise 500
   */
  @ExceptionHandler(DatabaseException.class)
  public ResponseEntity<Map<String, Object>> handleDatabase(DatabaseException e) {
    return databaseFailure(e);
  }

  /**
   * A transaction could not be opened, committed or rolled back. Nothing of the unit of work was
   * stored.
   *
   * @param e the failure
   * @return 503 when the database cannot be reached, otherwise 500
   */
  @ExceptionHandler(TransactionException.class)
  public ResponseEntity<Map<String, Object>> handleTransaction(TransactionException e) {
    LOG.log(Level.SEVERE, "Transaction failed", e);
    return databaseFailure(e);
  }

  /**
   * The file storage failed (an object store in SaaS). The cause stays in the log: it can name the
   * bucket or server paths.
   *
   * @param e the failure
   * @return 502 if the storage refused, 503 if it could not be reached
   */
  @ExceptionHandler(StorageException.class)
  public ResponseEntity<Map<String, Object>> handleStorage(StorageException e) {
    LOG.log(Level.SEVERE, "File storage failed: " + e.getMessage(), e);
    if (e.kind() == StorageException.Kind.REFUSED) {
      return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
          .body(ErrorBody.from(RequestErrorCode.STORAGE_REFUSED.with()));
    }
    return unavailable(RequestErrorCode.STORAGE_UNAVAILABLE.with());
  }

  /**
   * Everything else: a fault of the application. The answer names a reference that the log carries
   * next to the stack trace.
   *
   * @param e the failure
   * @return 500 with the reference
   */
  @ExceptionHandler(Exception.class)
  public ResponseEntity<Map<String, Object>> handleUnexpected(Exception e) {
    String reference = HexFormat.of().formatHex(RANDOM.generateSeed(4));
    LOG.log(Level.SEVERE, "Unexpected failure, reference " + reference, e);
    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
        .body(ErrorBody.from(RequestErrorCode.UNEXPECTED.with("reference", reference)));
  }

  /**
   * Spring's own refusals (unreadable body, missing parameter, wrong method, unsupported media
   * type, unknown path) keep their status and get a code instead of Spring's problem detail.
   */
  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception ex,
      Object body,
      HttpHeaders headers,
      HttpStatusCode statusCode,
      WebRequest request) {
    MessageCode code =
        switch (statusCode.value()) {
          case 404 -> RequestErrorCode.NOT_FOUND;
          case 405 -> RequestErrorCode.METHOD_NOT_ALLOWED;
          case 406, 415 -> RequestErrorCode.UNSUPPORTED_MEDIA_TYPE;
          case 413 -> ErrorCode.UPLOAD_TOO_LARGE; // only uploads are multipart
          default -> statusCode.is4xxClientError() ? RequestErrorCode.REQUEST_INVALID : null;
        };
    if (code == null) {
      return ResponseEntity.status(statusCode)
          .headers(headers)
          .body(handleUnexpected(ex).getBody());
    }
    return ResponseEntity.status(statusCode).headers(headers).body(ErrorBody.from(code.with()));
  }

  private static ResponseEntity<Map<String, Object>> databaseFailure(Throwable e) {
    if (unreachable(e)) {
      return unavailable(RequestErrorCode.DATABASE_UNAVAILABLE.with());
    }
    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
        .body(ErrorBody.from(ErrorCode.DATABASE_FAILED.with()));
  }

  private static ResponseEntity<Map<String, Object>> unavailable(UserMessage message) {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .header(HttpHeaders.RETRY_AFTER, RETRY_SECONDS)
        .body(ErrorBody.from(message));
  }

  /**
   * Whether a database failure means the database could not be reached (connection refused or lost,
   * pool exhausted, timeout), as opposed to a failed statement.
   *
   * @param failure the failure with its causes
   * @return true for a connection problem
   */
  static boolean unreachable(Throwable failure) {
    for (Throwable t = failure; t != null; t = t.getCause()) {
      if (t instanceof DataAccessResourceFailureException
          || t instanceof TransientDataAccessResourceException
          || t instanceof QueryTimeoutException
          || t instanceof CannotCreateTransactionException
          || t instanceof SQLTransientConnectionException
          || t instanceof SQLNonTransientConnectionException
          || t instanceof SQLException sql
              && sql.getSQLState() != null
              && sql.getSQLState().startsWith("08")) {
        return true;
      }
    }
    return false;
  }
}
