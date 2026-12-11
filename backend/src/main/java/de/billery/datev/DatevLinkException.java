package de.billery.datev;

import de.billery.api.error.UserFacing;
import de.billery.api.error.UserMessage;
import org.springframework.http.HttpStatus;

/**
 * A share-link request refused (#73): an unusable link (404), a wrong PIN (403) or a link locked by
 * wrong PINs (410). The link endpoint answers it with its status and message.
 */
public class DatevLinkException extends RuntimeException implements UserFacing {

  private static final long serialVersionUID = 1L;

  private final transient UserMessage message;
  private final HttpStatus httpStatus;

  /**
   * @param status the answer's status
   * @param message the message for the adviser
   */
  public DatevLinkException(HttpStatus status, UserMessage message) {
    super(message.text());
    this.httpStatus = status;
    this.message = message;
  }

  /**
   * @return the answer's status
   */
  public HttpStatus status() {
    return httpStatus;
  }

  @Override
  public UserMessage userMessage() {
    return message;
  }
}
