package com.fitnesscoach.knowledge;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Estado de activacion y disponibilidad del grounding documental")
public record KnowledgeStatusResponse(boolean enabled, boolean available) {}
