package com.fitnesscoach.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fitnesscoach.knowledge.CitationResponse;
import com.fitnesscoach.knowledge.GroundingStatus;
import com.fitnesscoach.knowledge.RagAnswerResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RagMetadataCodecTest {

  private static final UUID TRACE_ID = UUID.fromString("1a42f2ca-1ea4-4b35-a78f-75927880c78c");

  private final RagMetadataCodec codec =
      new RagMetadataCodec(new ObjectMapper().findAndRegisterModules());

  @Test
  void roundTripsGroundedMetadata() {
    RagMetadata original = groundedMetadata();

    assertThat(codec.read(codec.write(original))).isEqualTo(original);
  }

  @Test
  void readsLegacyEmptyRepresentationsAsEmptyMetadata() {
    assertThat(codec.read(null)).isEqualTo(RagMetadata.empty());
    assertThat(codec.read(" ")).isEqualTo(RagMetadata.empty());
    assertThat(codec.read("{}"))
        .satisfies(
            metadata -> {
              assertThat(metadata.groundingStatus()).isNull();
              assertThat(metadata.citations()).isEmpty();
            });
    assertThat(codec.write(null)).isEqualTo("{}");
  }

  @Test
  void rejectsGroundedMetadataWithoutCitations() {
    RagMetadata invalid =
        new RagMetadata(GroundingStatus.GROUNDED, List.of(), null, null, null, null);

    assertThatThrownBy(() -> codec.write(invalid))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("citations");
  }

  @Test
  void invalidStoredJsonDoesNotLeakPayloadInExceptionMessage() {
    String sensitivePayload = "{private-invalid-json";

    assertThatThrownBy(() -> codec.read(sensitivePayload))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageNotContaining(sensitivePayload);
  }

  @Test
  void metadataDefensivelyCopiesCitations() {
    ArrayList<CitationResponse> citations = new ArrayList<>();
    citations.add(citation());

    RagMetadata metadata =
        new RagMetadata(GroundingStatus.GROUNDED, citations, TRACE_ID, 20L, "rag-v1", "model");
    citations.clear();

    assertThat(metadata.citations()).containsExactly(citation());
    assertThatThrownBy(() -> metadata.citations().clear())
        .isInstanceOf(UnsupportedOperationException.class);
  }

  @Test
  void replyFactoriesPreserveGroundingTraceAndEraseFallbackAttribution() {
    RagAnswerResponse answer =
        new RagAnswerResponse(
            "Grounded answer",
            GroundingStatus.GROUNDED,
            List.of(citation()),
            TRACE_ID,
            42L,
            "rag-v1",
            "document-model");

    AiCoachReply grounded = AiCoachReply.grounded(answer.answer(), answer);
    AiCoachReply fallback = AiCoachReply.generalFallback("General answer", answer);

    assertThat(grounded.metadata()).isEqualTo(groundedMetadata());
    assertThat(fallback.metadata().groundingStatus()).isEqualTo(GroundingStatus.GENERAL_FALLBACK);
    assertThat(fallback.metadata().citations()).isEmpty();
    assertThat(fallback.metadata().traceId()).isEqualTo(TRACE_ID);
    assertThat(fallback.metadata().model()).isNull();
    assertThat(AiCoachReply.plain("plain").metadata()).isEqualTo(RagMetadata.empty());
  }

  @Test
  void groundedReplyRejectsUngroundedAttempt() {
    RagAnswerResponse abstention =
        new RagAnswerResponse(
            null, GroundingStatus.NO_EVIDENCE, List.of(), TRACE_ID, 5L, "rag-v1", null);

    assertThatThrownBy(() -> AiCoachReply.grounded("unsafe", abstention))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private RagMetadata groundedMetadata() {
    return new RagMetadata(
        GroundingStatus.GROUNDED, List.of(citation()), TRACE_ID, 42L, "rag-v1", "document-model");
  }

  private CitationResponse citation() {
    return new CitationResponse(
        UUID.fromString("5d7a9fa4-bef7-4f7e-a88c-c5209862c942"),
        "guide.pdf",
        12,
        81L,
        "S1",
        "Protein guidance",
        0.031);
  }
}
