package com.fitnesscoach.knowledge;

public class RagUnavailableException extends RuntimeException {

  private final String code;

  public RagUnavailableException(String message) {
    this("RAG_UNAVAILABLE", message);
  }

  public RagUnavailableException(String code, String message) {
    super(message);
    this.code = code;
  }

  public RagUnavailableException(String message, Throwable cause) {
    this("RAG_UNAVAILABLE", message, cause);
  }

  public RagUnavailableException(String code, String message, Throwable cause) {
    super(message, cause);
    this.code = code;
  }

  public String code() {
    return code;
  }
}
