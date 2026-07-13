package com.fitnesscoach.knowledge;

import jakarta.validation.constraints.AssertTrue;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.rag")
public record RagProperties(
    boolean enabled,
    URI serviceUrl,
    String internalToken,
    Duration answerTimeout,
    Duration uploadTimeout,
    DataSize maxFileSize,
    int historyLimit,
    int messageMaxChars,
    int contextMaxChars,
    int topK) {

  @AssertTrue(
      message = "app.rag.internal-token must contain at least 32 characters when RAG is enabled")
  public boolean hasValidInternalToken() {
    return !enabled || (internalToken != null && internalToken.length() >= 32);
  }
}
