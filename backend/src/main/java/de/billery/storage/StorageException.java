package de.billery.storage;

import java.io.IOException;

/**
 * The file storage behind the application failed, as opposed to a fault of the application itself:
 * {@code ApiExceptionHandler} answers 502 when the storage refused (for example wrong credentials)
 * and 503 when it could not be reached ({@code docs/reference/error-responses.md}).
 */
public class StorageException extends IOException {

  private static final long serialVersionUID = 1L;

  /** How the storage failed. */
  public enum Kind {
    /** It answered with an error: wrong credentials, missing bucket, refused request (502). */
    REFUSED,
    /** It could not be reached, timed out or was overloaded; a retry may work (503). */
    UNAVAILABLE
  }

  private final Kind failureKind;

  /**
   * @param kind how it failed
   * @param message what was being done, for the log
   * @param cause the storage's own error
   */
  public StorageException(Kind kind, String message, Throwable cause) {
    super(message, cause);
    this.failureKind = kind;
  }

  /**
   * @return how the storage failed
   */
  public Kind kind() {
    return failureKind;
  }
}
