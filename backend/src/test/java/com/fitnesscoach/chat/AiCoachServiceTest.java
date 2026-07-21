package com.fitnesscoach.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fitnesscoach.knowledge.CitationResponse;
import com.fitnesscoach.knowledge.GroundingStatus;
import com.fitnesscoach.knowledge.KnowledgeService;
import com.fitnesscoach.knowledge.PythonRagClient;
import com.fitnesscoach.knowledge.RagAnswerRequest;
import com.fitnesscoach.knowledge.RagAnswerResponse;
import com.fitnesscoach.knowledge.RagProperties;
import com.fitnesscoach.knowledge.RagUnavailableException;
import com.fitnesscoach.nutrition.DailyNutritionSummary;
import com.fitnesscoach.nutrition.FoodLogResponse;
import com.fitnesscoach.nutrition.FoodLogService;
import com.fitnesscoach.nutrition.FoodLogSource;
import com.fitnesscoach.nutrition.MealType;
import com.fitnesscoach.user.User;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AiCoachServiceTest {

  @Mock AiContextService aiContextService;
  @Mock FoodEstimationService foodEstimationService;
  @Mock PendingAiActionService pendingAiActionService;
  @Mock FoodLogService foodLogService;
  @Mock AiMemoryService aiMemoryService;
  @Mock AiCompletionClient completionClient;
  @Mock PythonRagClient pythonRagClient;
  @Mock RagProperties ragProperties;
  @Mock KnowledgeService knowledgeService;

  @InjectMocks AiCoachService aiCoachService;

  private final User user = User.builder().id(1L).email("a@b.com").build();
  private final ChatConversation conversation =
      ChatConversation.builder().id(7L).user(user).title("Coach").build();

  @Test
  void answersRemainingUsingRealDailySummaryWithoutRag() {
    when(aiContextService.build(1L, "cuanto me falta hoy"))
        .thenReturn(new AiContextSnapshot("ctx", true));
    when(foodLogService.todaySummary(1L)).thenReturn(summary());

    AiCoachReply response =
        aiCoachService.answer(1L, conversation, "cuanto me falta hoy", List.of(), false);

    assertThat(response.content()).contains("1080").contains("68");
    assertThat(response.metadata()).isEqualTo(RagMetadata.empty());
    verifyNoInteractions(pythonRagClient, completionClient);
  }

  @Test
  void createsPendingActionForMealEstimateWithoutRag() {
    when(aiContextService.build(1L, "he comido arroz con pollo"))
        .thenReturn(new AiContextSnapshot("ctx", true));
    when(foodEstimationService.estimate(any(), any()))
        .thenReturn(
            new FoodEstimate("Arroz con pollo", MealType.lunch, 720.0, 42.0, 80.0, 18.0, ""));

    AiCoachReply response =
        aiCoachService.answer(1L, conversation, "he comido arroz con pollo", List.of(), false);

    assertThat(response.content()).contains("si, registralo").contains("720");
    verify(pendingAiActionService).createFoodLogAction(any(), any());
    verifyNoInteractions(pythonRagClient, completionClient);
  }

  @Test
  void confirmationCreatesFoodLogWithoutRag() {
    PendingAiAction action = pendingAction();
    when(aiContextService.build(1L, "si, registralo"))
        .thenReturn(new AiContextSnapshot("ctx", true));
    when(pendingAiActionService.findActivePending(1L, 7L)).thenReturn(action);
    when(pendingAiActionService.confirmFoodLog(action)).thenReturn(savedFoodLog());
    when(foodLogService.todaySummary(1L)).thenReturn(summary());

    AiCoachReply response =
        aiCoachService.answer(1L, conversation, "si, registralo", List.of(), true);

    assertThat(response.content()).contains("He registrado").contains("1080");
    verifyNoInteractions(pythonRagClient, completionClient);
  }

  @Test
  void rejectionKeepsHitlBranchAheadOfRag() {
    PendingAiAction action = pendingAction();
    when(aiContextService.build(1L, "descarta la comida"))
        .thenReturn(new AiContextSnapshot("ctx", true));
    when(pendingAiActionService.findActivePending(1L, 7L)).thenReturn(action);

    AiCoachReply response =
        aiCoachService.answer(1L, conversation, "descarta la comida", List.of(), true);

    assertThat(response.content()).contains("No registro esa comida");
    verify(pendingAiActionService).reject(action);
    verifyNoInteractions(pythonRagClient, completionClient);
  }

  @Test
  void disabledRagFallsBackToGeneralProvider() {
    when(aiContextService.build(1L, "dame una cena ligera"))
        .thenReturn(new AiContextSnapshot("ctx", true));
    when(ragProperties.enabled()).thenReturn(false);
    when(completionClient.complete(any())).thenReturn("Respuesta generica");

    AiCoachReply response =
        aiCoachService.answer(1L, conversation, "dame una cena ligera", List.of(), false);

    assertThat(response.content()).isEqualTo("Respuesta generica");
    assertThat(response.metadata().groundingStatus()).isEqualTo(GroundingStatus.GENERAL_FALLBACK);
    verifyNoInteractions(pythonRagClient);
  }

  @Test
  void groundedQuestionUsesPythonAndKeepsCitations() {
    when(aiContextService.build(1L, "que dice la guia"))
        .thenReturn(new AiContextSnapshot("ctx", true));
    when(ragProperties.enabled()).thenReturn(true);
    when(ragProperties.historyLimit()).thenReturn(6);
    when(ragProperties.messageMaxChars()).thenReturn(2000);
    when(ragProperties.contextMaxChars()).thenReturn(6000);
    when(ragProperties.topK()).thenReturn(5);
    when(pythonRagClient.answer(eq(1L), any())).thenReturn(groundedResponse());
    when(knowledgeService.syncAndFilterPublishedAnswer(eq(1L), any()))
        .thenAnswer(invocation -> invocation.getArgument(1));

    AiCoachReply reply =
        aiCoachService.answer(1L, conversation, "que dice la guia", List.of(), false);

    assertThat(reply.content()).isEqualTo("Respuesta basada en guia [S1]");
    assertThat(reply.metadata().groundingStatus()).isEqualTo(GroundingStatus.GROUNDED);
    assertThat(reply.metadata().citations()).hasSize(1);
    verifyNoInteractions(completionClient);
  }

  @Test
  void ragRequestBoundsHistoryAndExcludesCurrentQuestion() {
    String question = "q".repeat(2100);
    when(aiContextService.build(1L, question))
        .thenReturn(new AiContextSnapshot("c".repeat(6100), true));
    when(ragProperties.enabled()).thenReturn(true);
    when(ragProperties.historyLimit()).thenReturn(6);
    when(ragProperties.messageMaxChars()).thenReturn(2000);
    when(ragProperties.contextMaxChars()).thenReturn(6000);
    when(ragProperties.topK()).thenReturn(5);
    when(pythonRagClient.answer(eq(1L), any())).thenReturn(groundedResponse());
    when(knowledgeService.syncAndFilterPublishedAnswer(eq(1L), any()))
        .thenAnswer(invocation -> invocation.getArgument(1));
    List<Map<String, String>> history = new ArrayList<>();
    for (int index = 0; index < 8; index++) {
      history.add(
          Map.of("role", index % 2 == 0 ? "user" : "assistant", "content", "x".repeat(2100)));
    }

    aiCoachService.answer(1L, conversation, question, history, false);

    ArgumentCaptor<RagAnswerRequest> requestCaptor =
        ArgumentCaptor.forClass(RagAnswerRequest.class);
    verify(pythonRagClient).answer(eq(1L), requestCaptor.capture());
    RagAnswerRequest request = requestCaptor.getValue();
    assertThat(request.question()).hasSize(2000);
    assertThat(request.userContext()).hasSize(6000);
    assertThat(request.history()).hasSize(6);
    assertThat(request.history()).noneMatch(message -> message.content().equals(question));
    assertThat(request.history()).allMatch(message -> message.content().length() == 2000);
    assertThat(request.topK()).isEqualTo(5);
  }

  @Test
  void noEvidenceFallsBackWithoutCitationsAndKeepsTrace() {
    when(aiContextService.build(1L, "pregunta")).thenReturn(new AiContextSnapshot("ctx", true));
    enableRagDefaults();
    RagAnswerResponse abstention = noEvidenceResponse(GroundingStatus.NO_EVIDENCE);
    when(pythonRagClient.answer(eq(1L), any())).thenReturn(abstention);
    when(knowledgeService.syncAndFilterPublishedAnswer(1L, abstention)).thenReturn(abstention);
    when(completionClient.complete(any())).thenReturn("Respuesta general");

    AiCoachReply reply = aiCoachService.answer(1L, conversation, "pregunta", List.of(), false);

    assertThat(reply.content()).isEqualTo("Respuesta general");
    assertThat(reply.metadata().groundingStatus()).isEqualTo(GroundingStatus.NO_EVIDENCE);
    assertThat(reply.metadata().citations()).isEmpty();
    assertThat(reply.metadata().traceId()).isEqualTo(abstention.traceId());
    assertThat(reply.metadata().model()).isNull();
  }

  @Test
  void noDocumentsFallsBackToGeneralProvider() {
    when(aiContextService.build(1L, "pregunta")).thenReturn(new AiContextSnapshot("ctx", true));
    enableRagDefaults();
    when(pythonRagClient.answer(eq(1L), any()))
        .thenReturn(noEvidenceResponse(GroundingStatus.NO_DOCUMENTS));
    when(knowledgeService.syncAndFilterPublishedAnswer(eq(1L), any()))
        .thenAnswer(invocation -> invocation.getArgument(1));
    when(completionClient.complete(any())).thenReturn("Respuesta general");

    AiCoachReply reply = aiCoachService.answer(1L, conversation, "pregunta", List.of(), false);

    assertThat(reply.metadata().groundingStatus()).isEqualTo(GroundingStatus.NO_DOCUMENTS);
    assertThat(reply.metadata().citations()).isEmpty();
  }

  @Test
  void timeoutFallsBackWithoutLeakingRagMetadata() {
    when(aiContextService.build(1L, "pregunta")).thenReturn(new AiContextSnapshot("ctx", true));
    enableRagDefaults();
    when(pythonRagClient.answer(eq(1L), any()))
        .thenThrow(new RagUnavailableException("RAG_TIMEOUT", "temporarily unavailable"));
    when(completionClient.complete(any())).thenReturn("Respuesta general");

    AiCoachReply reply = aiCoachService.answer(1L, conversation, "pregunta", List.of(), false);

    assertThat(reply.content()).isEqualTo("Respuesta general");
    assertThat(reply.metadata())
        .isEqualTo(
            new RagMetadata(GroundingStatus.GENERAL_FALLBACK, List.of(), null, null, null, null));
  }

  @Test
  void malformedGroundedContractFallsBackWithoutCitations() {
    when(aiContextService.build(1L, "pregunta")).thenReturn(new AiContextSnapshot("ctx", true));
    enableRagDefaults();
    when(pythonRagClient.answer(eq(1L), any()))
        .thenReturn(
            new RagAnswerResponse(
                "unsafe",
                GroundingStatus.GROUNDED,
                List.of(),
                UUID.randomUUID(),
                1L,
                "rag-v1",
                "model"));
    when(knowledgeService.syncAndFilterPublishedAnswer(eq(1L), any()))
        .thenAnswer(invocation -> invocation.getArgument(1));
    when(completionClient.complete(any())).thenReturn("Respuesta general");

    AiCoachReply reply = aiCoachService.answer(1L, conversation, "pregunta", List.of(), false);

    assertThat(reply.content()).isEqualTo("Respuesta general");
    assertThat(reply.metadata().citations()).isEmpty();
    assertThat(reply.metadata().groundingStatus()).isEqualTo(GroundingStatus.GENERAL_FALLBACK);
  }

  private void enableRagDefaults() {
    when(ragProperties.enabled()).thenReturn(true);
    when(ragProperties.historyLimit()).thenReturn(6);
    when(ragProperties.messageMaxChars()).thenReturn(2000);
    when(ragProperties.contextMaxChars()).thenReturn(6000);
    when(ragProperties.topK()).thenReturn(5);
  }

  private RagAnswerResponse groundedResponse() {
    return new RagAnswerResponse(
        "Respuesta basada en guia [S1]",
        GroundingStatus.GROUNDED,
        List.of(citation()),
        UUID.fromString("1a42f2ca-1ea4-4b35-a78f-75927880c78c"),
        42L,
        "rag-v1",
        "document-model");
  }

  private RagAnswerResponse noEvidenceResponse(GroundingStatus status) {
    return new RagAnswerResponse(
        null,
        status,
        List.of(),
        UUID.fromString("1a42f2ca-1ea4-4b35-a78f-75927880c78c"),
        12L,
        "rag-v1",
        null);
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

  private PendingAiAction pendingAction() {
    return PendingAiAction.builder()
        .id(12L)
        .conversation(conversation)
        .user(user)
        .status(PendingAiActionStatus.pending)
        .expiresAt(Instant.now().plusSeconds(120))
        .build();
  }

  private FoodLogResponse savedFoodLog() {
    return new FoodLogResponse(
        1L,
        LocalDate.now(),
        MealType.lunch,
        "Arroz con pollo",
        720.0,
        42.0,
        80.0,
        18.0,
        FoodLogSource.ai_estimate,
        0.8,
        Instant.now(),
        null);
  }

  private DailyNutritionSummary summary() {
    return new DailyNutritionSummary(
        LocalDate.now(),
        2360.0,
        1280.0,
        1080.0,
        160.0,
        92.0,
        68.0,
        286.0,
        140.0,
        146.0,
        64.0,
        41.0,
        23.0,
        430,
        850.0);
  }
}
