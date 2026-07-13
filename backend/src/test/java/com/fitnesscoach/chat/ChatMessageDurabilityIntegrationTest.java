package com.fitnesscoach.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.fitnesscoach.user.User;
import com.fitnesscoach.user.UserRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties = "RAG_ENABLED=false")
class ChatMessageDurabilityIntegrationTest {

  @Autowired private ChatService chatService;
  @Autowired private ChatMessageRepository messageRepository;
  @Autowired private ChatConversationRepository conversationRepository;
  @Autowired private UserRepository userRepository;
  @MockitoBean private AiCoachService aiCoachService;

  @Test
  void providerFailureDoesNotRollBackUserMessage() {
    User user =
        userRepository.save(
            User.builder()
                .email("rag-durability-" + UUID.randomUUID() + "@example.test")
                .password("not-used-in-this-test")
                .build());
    ChatConversation conversation =
        conversationRepository.save(
            ChatConversation.builder().user(user).title("Durability test").build());
    when(aiCoachService.answer(eq(user.getId()), any(), eq("hola"), any(), eq(false)))
        .thenThrow(new IllegalStateException("both providers unavailable"));

    try {
      assertThatThrownBy(
              () ->
                  chatService.sendMessage(
                      conversation.getId(), user.getId(), new ChatRequest("hola")))
          .isInstanceOf(IllegalStateException.class);

      List<ChatMessage> persisted =
          messageRepository.findByConversationIdOrderByCreatedAtAsc(conversation.getId());
      assertThat(persisted)
          .singleElement()
          .satisfies(
              message -> {
                assertThat(message.getRole()).isEqualTo(MessageRole.user);
                assertThat(message.getContent()).isEqualTo("hola");
              });
    } finally {
      messageRepository
          .findByConversationIdOrderByCreatedAtAsc(conversation.getId())
          .forEach(messageRepository::delete);
      conversationRepository.deleteById(conversation.getId());
      userRepository.deleteById(user.getId());
    }
  }
}
