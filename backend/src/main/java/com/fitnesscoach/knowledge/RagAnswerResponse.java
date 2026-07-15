package com.fitnesscoach.knowledge;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

@Schema(description = "Respuesta interna con estado de grounding y trazabilidad")
public record RagAnswerResponse(
    String answer,
    GroundingStatus groundingStatus,
    List<CitationResponse> citations,
    UUID traceId,
    Long latencyMs,
    String promptVersion,
    String model,
    String ragEngine,
    String retrievalMode,
    Integer retrievedChunkCount) {

  public RagAnswerResponse(
      String answer,
      GroundingStatus groundingStatus,
      List<CitationResponse> citations,
      UUID traceId,
      Long latencyMs,
      String promptVersion,
      String model) {
    this(
        answer,
        groundingStatus,
        citations,
        traceId,
        latencyMs,
        promptVersion,
        model,
        null,
        null,
        null);
  }

  public RagAnswerResponse {
    citations = citations == null ? List.of() : List.copyOf(citations);
  }

  public boolean isGrounded() {
    return groundingStatus == GroundingStatus.GROUNDED
        && answer != null
        && !answer.isBlank()
        && !citations.isEmpty();
  }

  public boolean isAbstention() {
    return (groundingStatus == GroundingStatus.NO_EVIDENCE
            || groundingStatus == GroundingStatus.NO_DOCUMENTS)
        && (answer == null || answer.isBlank())
        && citations.isEmpty();
  }
}
