package com.fitnesscoach.knowledge;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Solicitud interna acotada de respuesta documental")
public record RagAnswerRequest(
    String question, String userContext, List<RagHistoryMessage> history, int topK) {

  public RagAnswerRequest {
    history = history == null ? List.of() : List.copyOf(history);
  }
}
