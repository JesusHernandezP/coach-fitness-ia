package com.fitnesscoach.knowledge;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(description = "Referencia verificable a un fragmento de una fuente privada")
public record CitationResponse(
    UUID documentId,
    String fileName,
    int page,
    long chunkId,
    String sourceId,
    String snippet,
    double score) {}
