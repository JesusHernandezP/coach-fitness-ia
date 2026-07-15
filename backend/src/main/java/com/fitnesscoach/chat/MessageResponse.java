package com.fitnesscoach.chat;

import com.fitnesscoach.knowledge.CitationResponse;
import com.fitnesscoach.knowledge.GroundingStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Schema(description = "Mensaje de chat con trazabilidad documental opcional")
public record MessageResponse(
    Long id,
    MessageRole role,
    String content,
    Instant createdAt,
    GroundingStatus groundingStatus,
    List<CitationResponse> citations,
    UUID traceId,
    Long latencyMs,
    String promptVersion,
    String model,
    String ragEngine,
    String retrievalMode,
    Integer retrievedChunkCount) {

  public MessageResponse {
    citations = citations == null ? List.of() : List.copyOf(citations);
  }

  static MessageResponse from(ChatMessage message, RagMetadataCodec codec) {
    RagMetadata metadata = codec.read(message.getRagMetadata());
    return new MessageResponse(
        message.getId(),
        message.getRole(),
        message.getContent(),
        message.getCreatedAt(),
        metadata.groundingStatus(),
        metadata.citations(),
        metadata.traceId(),
        metadata.latencyMs(),
        metadata.promptVersion(),
        metadata.model(),
        metadata.ragEngine(),
        metadata.retrievalMode(),
        metadata.retrievedChunkCount());
  }
}
