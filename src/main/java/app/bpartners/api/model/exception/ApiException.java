package app.bpartners.api.model.exception;

import lombok.Getter;
import org.springframework.http.HttpStatusCode;

public class ApiException extends RuntimeException {

  @Getter private final ExceptionType type;
  @Getter private final HttpStatusCode statusCode;

  public ApiException(ExceptionType type, String message) {
    this(type, message, null);
  }

  public ApiException(ExceptionType type, String message, HttpStatusCode statusCode) {
    super(message);
    this.type = type;
    this.statusCode = statusCode;
  }

  public ApiException(ExceptionType type, Exception source) {
    super(source);
    this.type = type;
    this.statusCode = null;
  }

  public enum ExceptionType {
    CLIENT_EXCEPTION,
    SERVER_EXCEPTION
  }
}
