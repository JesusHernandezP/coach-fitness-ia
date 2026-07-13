package com.fitnesscoach.knowledge;

import java.time.Instant;
import java.util.UUID;

public record KnowledgeDocumentResponse(
    UUID id,
    String fileName,
    String status,
    int pageCount,
    int ocrPageCount,
    int chunkCount,
    Instant createdAt) {}
