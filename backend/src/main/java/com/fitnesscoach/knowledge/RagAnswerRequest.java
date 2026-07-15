package com.fitnesscoach.knowledge;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Solicitud interna acotada de respuesta documental")
public record RagAnswerRequest(
    String question,
    String userContext,
    List<RagHistoryMessage> history,
    int topK,
    String ragEngine) {

  public RagAnswerRequest(
      String question, String userContext, List<RagHistoryMessage> history, int topK) {
    this(question, userContext, history, topK, null);
  }

  public RagAnswerRequest {
    history = history == null ? List.of() : List.copyOf(history);
  }
}
