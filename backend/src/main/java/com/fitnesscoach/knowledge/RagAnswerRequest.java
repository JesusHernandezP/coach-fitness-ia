package com.fitnesscoach.knowledge;

import java.util.List;

public record RagAnswerRequest(
    String question, String userContext, List<RagHistoryMessage> history, int topK) {

  public RagAnswerRequest {
    history = history == null ? List.of() : List.copyOf(history);
  }
}
