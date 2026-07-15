package com.fitnesscoach.knowledge;

import java.util.UUID;

public record RagErrorResponse(
    String timestamp,
    int status,
    String error,
    String code,
    String message,
    String path,
    UUID traceId) {}
