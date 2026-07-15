package com.fitnesscoach.chat;

import com.fitnesscoach.knowledge.CitationResponse;
import com.fitnesscoach.knowledge.GroundingStatus;
import java.util.List;
import java.util.UUID;

public record RagMetadata(
    GroundingStatus groundingStatus,
    List<CitationResponse> citations,
    UUID traceId,
    Long latencyMs,
    String promptVersion,
    String model,
    String ragEngine,
    String retrievalMode,
    Integer retrievedChunkCount) {

  public RagMetadata(
      GroundingStatus groundingStatus,
      List<CitationResponse> citations,
      UUID traceId,
      Long latencyMs,
      String promptVersion,
      String model) {
    this(groundingStatus, citations, traceId, latencyMs, promptVersion, model, null, null, null);
  }

  public RagMetadata {
    citations = citations == null ? List.of() : List.copyOf(citations);
  }

  public static RagMetadata empty() {
    return new RagMetadata(null, List.of(), null, null, null, null, null, null, null);
  }
}
