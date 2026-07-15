package com.fitnesscoach.knowledge;

import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(RagProperties.class)
public class RagConfiguration {

  @Bean("ragAnswerRestClient")
  RestClient ragAnswerRestClient(RagProperties properties) {
    return restClient(properties, properties.answerTimeout());
  }

  @Bean("ragUploadRestClient")
  RestClient ragUploadRestClient(RagProperties properties) {
    return restClient(properties, properties.uploadTimeout());
  }

  private RestClient restClient(RagProperties properties, Duration readTimeout) {
    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(Duration.ofSeconds(3));
    requestFactory.setReadTimeout(readTimeout);
    return RestClient.builder()
        .baseUrl(properties.serviceUrl().toString())
        .requestFactory(requestFactory)
        .build();
  }
}
