package com.fitnesscoach.chat;

import java.util.List;
import java.util.Map;

/** Provider-neutral port so coaching logic is independent from the current free-tier adapter. */
public interface AiCompletionClient {

  String complete(List<Map<String, String>> messages);
}
