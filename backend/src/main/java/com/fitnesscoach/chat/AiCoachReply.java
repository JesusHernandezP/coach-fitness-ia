package com.fitnesscoach.chat;

import com.fitnesscoach.knowledge.GroundingStatus;
import com.fitnesscoach.knowledge.RagAnswerResponse;
import java.util.List;

public record AiCoachReply(String content, RagMetadata metadata) {

  public AiCoachReply {
    metadata = metadata == null ? RagMetadata.empty() : metadata;
  }

  public static AiCoachReply plain(String content) {
    return new AiCoachReply(content, RagMetadata.empty());
  }

  public static AiCoachReply grounded(String content, RagAnswerResponse response) {
    if (!response.isGrounded()) {
      throw new IllegalArgumentException("Grounded reply requires citations");
    }
    return new AiCoachReply(
        content,
        new RagMetadata(
            GroundingStatus.GROUNDED,
            response.citations(),
            response.traceId(),
            response.latencyMs(),
            response.promptVersion(),
            response.model(),
            response.ragEngine(),
            response.retrievalMode(),
            response.retrievedChunkCount()));
  }

  public static AiCoachReply generalFallback(String content) {
    return new AiCoachReply(
        content,
        new RagMetadata(GroundingStatus.GENERAL_FALLBACK, List.of(), null, null, null, null));
  }

  public static AiCoachReply generalFallback(String content, RagAnswerResponse attempt) {
    return new AiCoachReply(
        content,
        new RagMetadata(
            GroundingStatus.GENERAL_FALLBACK,
            List.of(),
            attempt.traceId(),
            attempt.latencyMs(),
            attempt.promptVersion(),
            null,
            attempt.ragEngine(),
            attempt.retrievalMode(),
            attempt.retrievedChunkCount()));
  }

  public static AiCoachReply abstentionFallback(String content, RagAnswerResponse attempt) {
    return new AiCoachReply(
        content,
        new RagMetadata(
            attempt.groundingStatus(),
            List.of(),
            attempt.traceId(),
            attempt.latencyMs(),
            attempt.promptVersion(),
            null,
            attempt.ragEngine(),
            attempt.retrievalMode(),
            attempt.retrievedChunkCount()));
  }
}
