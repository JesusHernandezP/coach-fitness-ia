package com.fitnesscoach.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

class RagPropertiesTest {

  @Test
  void allowsBlankTokenWhenDisabled() {
    assertThat(properties(false, "").hasValidInternalToken()).isTrue();
  }

  @Test
  void rejectsBlankTokenWhenEnabled() {
    assertThat(properties(true, "").hasValidInternalToken()).isFalse();
  }

  @Test
  void acceptsConfiguredTokenWhenEnabled() {
    assertThat(
            properties(true, "test-internal-token-at-least-32-characters").hasValidInternalToken())
        .isTrue();
  }

  private RagProperties properties(boolean enabled, String token) {
    return new RagProperties(
        enabled,
        URI.create("http://rag-service:8000"),
        token,
        Duration.ofSeconds(15),
        Duration.ofSeconds(120),
        DataSize.ofMegabytes(15),
        6,
        2000,
        6000,
        5);
  }
}
