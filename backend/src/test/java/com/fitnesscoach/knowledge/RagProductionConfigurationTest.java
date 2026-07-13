package com.fitnesscoach.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

class RagProductionConfigurationTest {

  private final YamlPropertySourceLoader loader = new YamlPropertySourceLoader();

  @Test
  void baseConfigurationIsRollbackSafeAndBoundsUploads() throws IOException {
    PropertySource<?> source = load("application.yml");

    assertThat(source.getProperty("app.rag.enabled")).isEqualTo("${RAG_ENABLED:false}");
    assertThat(source.getProperty("spring.servlet.multipart.max-file-size")).isEqualTo("15MB");
    assertThat(source.getProperty("spring.servlet.multipart.max-request-size")).isEqualTo("16MB");
    assertThat(source.getProperty("app.rag.history-limit")).isEqualTo(6);
    assertThat(source.getProperty("app.rag.top-k")).isEqualTo(5);
  }

  @Test
  void productionDemoEnablesRagUnlessRollbackFlagIsExplicit() throws IOException {
    PropertySource<?> source = load("application-prod.yml");

    assertThat(source.getProperty("app.rag.enabled")).isEqualTo("${RAG_ENABLED:true}");
  }

  private PropertySource<?> load(String resource) throws IOException {
    return loader.load(resource, new ClassPathResource(resource)).getFirst();
  }
}
