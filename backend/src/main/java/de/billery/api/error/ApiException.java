package de.billery.api.error;

import org.springframework.http.HttpStatus;

/**
 * A refused request with its HTTP status and a coded message for the user; {@code
 * ApiExceptionHandler} answers with both. Controllers throw it instead of answering with an empty
 * body, so every error answer carries a code ({@code docs/reference/error-responses.md}).
 */
public class ApiException extends RuntimeException implements UserFacing {

  private static final long serialVersionUID = 1L;

  /** The answer's status. */
  private final HttpStatus answerStatus;

  /** The message with its code. */
  private final transient UserMessage coded;

  /**
   * @param status the answer's status, a 4xx
   * @param message what is wrong, for the user
   */
  public ApiException(HttpStatus status, UserMessage message) {
    super(message.text());
    this.answerStatus = status;
    this.coded = message;
  }

  /**
   * @param status the answer's status, a 4xx
   * @param message what is wrong, for the user
   * @param cause the check that failed
   */
  public ApiException(HttpStatus status, UserMessage message, Throwable cause) {
    super(message.text(), cause);
    this.answerStatus = status;
    this.coded = message;
  }

  /**
   * 404: the addressed object does not exist.
   *
   * @param code which object
   * @return the exception
   */
  public static ApiException notFound(MessageCode code) {
    return new ApiException(HttpStatus.NOT_FOUND, code.with());
  }

  /**
   * 400: the input is not acceptable.
   *
   * @param code what is wrong
   * @return the exception
   */
  public static ApiException badRequest(MessageCode code) {
    return new ApiException(HttpStatus.BAD_REQUEST, code.with());
  }

  /**
   * 400: the input is not acceptable, found by a check that failed.
   *
   * @param code what is wrong
   * @param cause the failed check
   * @return the exception
   */
  public static ApiException badRequest(MessageCode code, Throwable cause) {
    return new ApiException(HttpStatus.BAD_REQUEST, code.with(), cause);
  }

  /**
   * 403: the caller may not do this.
   *
   * @param code why not
   * @return the exception
   */
  public static ApiException forbidden(MessageCode code) {
    return new ApiException(HttpStatus.FORBIDDEN, code.with());
  }

  /**
   * @return the answer's status
   */
  public HttpStatus status() {
    return answerStatus;
  }

  @Override
  public UserMessage userMessage() {
    return coded;
  }
}
