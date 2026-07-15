package com.fitnesscoach.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@ExtendWith(MockitoExtension.class)
class ChatMessagePersistenceServiceTest {

  @Mock ChatConversationRepository conversationRepository;
  @Mock ChatMessageRepository messageRepository;
  private ChatMessagePersistenceService service;

  @BeforeEach
  void setUp() {
    service = new ChatMessagePersistenceService(conversationRepository, messageRepository);
  }

  @Test
  void savesUserMessageInIndependentTransaction() throws Exception {
    ChatConversation conversation = ChatConversation.builder().id(7L).build();
    when(conversationRepository.getReferenceById(7L)).thenReturn(conversation);
    when(messageRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

    ChatMessage saved = service.saveUserMessage(7L, "pregunta privada");

    ArgumentCaptor<ChatMessage> messageCaptor = ArgumentCaptor.forClass(ChatMessage.class);
    verify(messageRepository).save(messageCaptor.capture());
    assertThat(saved).isSameAs(messageCaptor.getValue());
    assertThat(saved.getConversation()).isSameAs(conversation);
    assertThat(saved.getRole()).isEqualTo(MessageRole.user);
    assertThat(saved.getContent()).isEqualTo("pregunta privada");

    Method method =
        ChatMessagePersistenceService.class.getMethod("saveUserMessage", Long.class, String.class);
    Transactional transactional = method.getAnnotation(Transactional.class);
    assertThat(transactional).isNotNull();
    assertThat(transactional.propagation()).isEqualTo(Propagation.REQUIRES_NEW);
  }
}
