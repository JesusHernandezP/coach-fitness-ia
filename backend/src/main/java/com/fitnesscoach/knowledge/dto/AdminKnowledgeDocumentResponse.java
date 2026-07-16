package com.fitnesscoach.knowledge.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

@Schema(description = "Documento documental administrable")
public record AdminKnowledgeDocumentResponse(
    UUID id,
    String fileName,
    String status,
    int version,
    boolean active,
    Integer pageCount,
    Integer ocrPageCount,
    boolean ocrUsed,
    Integer chunkCount,
    String errorCode,
    String errorMessage,
    Instant createdAt,
    Instant updatedAt) {}
