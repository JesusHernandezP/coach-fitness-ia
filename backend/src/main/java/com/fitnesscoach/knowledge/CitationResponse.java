package com.fitnesscoach.knowledge;

import java.util.UUID;

public record CitationResponse(
    UUID documentId,
    String fileName,
    int page,
    long chunkId,
    String sourceId,
    String snippet,
    double score) {}
