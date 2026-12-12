package de.billery.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import de.billery.db.DatabaseException;
import de.billery.storage.StorageException;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.CannotCreateTransactionException;

/** Failures: whose problem the status names, and that no internals reach the answer. */
class FailureExceptionHandlerTest {

  private final FailureExceptionHandler handler = new FailureExceptionHandler();

  @Test
  void aFailedStatementIsTheServersFaultWithoutLeakingSql() {
    var response =
        handler.handleDatabase(
            new DatabaseException("save invoice", new SQLException("FK violation on table x")));

    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
    assertEquals("database.failed", response.getBody().get("code"));
    assertFalse(response.getBody().toString().contains("FK violation"));
  }

  @Test
  void anUnreachableDatabaseIsUnavailableWithARetryHint() {
    for (Throwable cause :
        new Throwable[] {
          new CannotGetJdbcConnectionException("pool exhausted"),
          new SQLTransientConnectionException("timeout"),
          new SQLException("connection refused", "08001")
        }) {
      var response = handler.handleDatabase(new DatabaseException("load invoices", cause));

      assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode(), cause.toString());
      assertEquals("server.databaseUnavailable", response.getBody().get("code"));
      assertEquals(
          FailureExceptionHandler.RETRY_SECONDS,
          response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
    }
    var transaction =
        handler.handleTransaction(new CannotCreateTransactionException("no connection"));
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, transaction.getStatusCode());
  }

  @Test
  void aStorageThatRefusesIsABadGatewayOneThatIsGoneIsUnavailable() {
    var refused =
        handler.handleStorage(
            new StorageException(
                StorageException.Kind.REFUSED,
                "Upload to the object store failed (the store answered 403)",
                new IllegalStateException("SignatureDoesNotMatch in bucket secret-bucket")));
    assertEquals(HttpStatus.BAD_GATEWAY, refused.getStatusCode());
    assertEquals("server.storageRefused", refused.getBody().get("code"));
    assertFalse(refused.getBody().toString().contains("secret-bucket"));

    var gone =
        handler.handleStorage(
            new StorageException(StorageException.Kind.UNAVAILABLE, "no answer", null));
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, gone.getStatusCode());
    assertEquals("server.storageUnavailable", gone.getBody().get("code"));
    assertTrue(gone.getHeaders().containsHeader(HttpHeaders.RETRY_AFTER));
  }

  @Test
  void anythingElseIsAFaultWithAReferenceForTheLog() {
    var response = handler.handleUnexpected(new IllegalStateException("/srv/billery/secret"));

    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
    assertEquals("server.unexpected", response.getBody().get("code"));
    String message = (String) response.getBody().get("message");
    assertTrue(message.matches(".*Kennung [0-9a-f]{8}\\).*"), message);
    assertFalse(response.getBody().toString().contains("/srv/billery"));
  }
}
