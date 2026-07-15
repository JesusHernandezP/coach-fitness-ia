package com.fitnesscoach.knowledge;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

@Schema(description = "Estado de una fuente PDF privada indexada")
public record KnowledgeDocumentResponse(
    UUID id,
    String fileName,
    String status,
    int pageCount,
    int ocrPageCount,
    int chunkCount,
    Instant createdAt) {}
