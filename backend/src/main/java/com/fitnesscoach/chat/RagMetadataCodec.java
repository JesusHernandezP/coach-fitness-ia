package com.fitnesscoach.chat;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fitnesscoach.knowledge.GroundingStatus;
import org.springframework.stereotype.Component;

@Component
public class RagMetadataCodec {

  private final ObjectMapper objectMapper;

  public RagMetadataCodec(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  public RagMetadata read(String json) {
    if (json == null || json.isBlank() || "{}".equals(json.strip())) {
      return RagMetadata.empty();
    }
    try {
      return objectMapper.readValue(json, RagMetadata.class);
    } catch (JsonProcessingException exception) {
      throw new IllegalStateException("Stored RAG metadata is invalid", exception);
    }
  }

  public String write(RagMetadata metadata) {
    if (metadata == null || metadata.equals(RagMetadata.empty())) {
      return "{}";
    }
    if (metadata.groundingStatus() == GroundingStatus.GROUNDED && metadata.citations().isEmpty()) {
      throw new IllegalArgumentException("Grounded metadata requires citations");
    }
    try {
      return objectMapper.writeValueAsString(metadata);
    } catch (JsonProcessingException exception) {
      throw new IllegalStateException("RAG metadata cannot be serialized", exception);
    }
  }
}
