package com.fitnesscoach.knowledge;

import org.springframework.http.HttpStatus;

public class KnowledgeException extends RuntimeException {

  private final HttpStatus status;
  private final String code;

  public KnowledgeException(HttpStatus status, String code, String message) {
    super(message);
    this.status = status;
    this.code = code;
  }

  public KnowledgeException(HttpStatus status, String code, String message, Throwable cause) {
    super(message, cause);
    this.status = status;
    this.code = code;
  }

  public HttpStatus status() {
    return status;
  }

  public String code() {
    return code;
  }
}
