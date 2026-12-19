package com.getgist.api;

/** Base class for all errors raised by the Gist SDK. */
public class Error extends RuntimeException {
  public Error(String message) {
    super(message);
  }

  public Error(String message, Throwable cause) {
    super(message, cause);
  }
}
