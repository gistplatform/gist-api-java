package com.getgist.api;

/** Transport or network failure. The originating exception is retained as the cause. */
public class ConnectionError extends Error {
  public ConnectionError(Throwable cause) {
    super(format(cause), cause);
  }

  public ConnectionError(String message, Throwable cause) {
    super(message, cause);
  }

  static String format(Throwable cause) {
    if (cause == null) {
      return "Connection failed";
    }
    String message = cause.getMessage();
    return message == null ? cause.getClass().getName() : cause.getClass().getName() + ": " + message;
  }
}
