package com.fitnesscoach.knowledge;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Turno previo acotado enviado al grounding documental")
public record RagHistoryMessage(String role, String content) {}
