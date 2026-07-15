import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { RAG_ENABLED } from '../../core/features/rag-feature.token';
import { ProfileService } from '../profile/profile.service';
import { ChatComponent } from './chat.component';
import { ChatService } from './chat.service';

function assistantEstimateMessage() {
  return {
    id: 11,
    role: 'assistant' as const,
    content: 'He estimado 420 kcal para tu comida; si, registralo si te encaja.',
    createdAt: '2026-07-13T09:30:00Z',
  };
}

function createChatService() {
  return {
    getConversations: vi
      .fn()
      .mockReturnValue(of([{ id: 7, title: 'Hoy', createdAt: '2026-07-13T08:00:00Z' }])),
    createConversation: vi.fn(),
    getMessages: vi.fn().mockReturnValue(
      of([
        {
          id: 10,
          role: 'assistant',
          content: 'Respuesta con grounding',
          createdAt: '2026-07-13T09:00:00Z',
          groundingStatus: 'GROUNDED',
          citations: [
            {
              documentId: 'doc-1',
              fileName: 'guia.pdf',
              page: 12,
              chunkId: 81,
              sourceId: 'S1',
              snippet: 'Distribuya la ingesta',
              score: 0.03,
            },
          ],
          traceId: 'trace-1',
          latencyMs: 842,
          promptVersion: 'rag-answer-v1',
          model: 'llama-3.3-70b-versatile',
        },
      ]),
    ),
    sendMessage: vi.fn(),
  };
}

describe('ChatComponent', () => {
  async function setup(ragEnabled: boolean, getMessagesOverride?: ReturnType<typeof of>) {
    const chatService = createChatService();
    if (getMessagesOverride) {
      chatService.getMessages = vi.fn().mockReturnValue(getMessagesOverride);
    }

    await TestBed.configureTestingModule({
      imports: [ChatComponent],
      providers: [
        { provide: ChatService, useValue: chatService },
        {
          provide: ProfileService,
          useValue: { getProfile: vi.fn().mockReturnValue(of({ displayName: 'Alicia' })) },
        },
        { provide: RAG_ENABLED, useValue: ragEnabled },
      ],
    }).compileComponents();

    return { fixture: TestBed.createComponent(ChatComponent), chatService };
  }

  it('renders grounded metadata and citation rail when rag is enabled', async () => {
    const { fixture, chatService } = await setup(true);
    fixture.detectChanges();
    fixture.componentInstance.selectConversation({
      id: 7,
      title: 'Hoy',
      createdAt: '2026-07-13T08:00:00Z',
    });
    fixture.detectChanges();

    expect(chatService.getMessages).toHaveBeenCalledWith(7);
    expect(fixture.nativeElement.textContent).toContain('Basada en tus fuentes');
    expect(fixture.nativeElement.textContent).toContain('[S1] guia.pdf · p. 12');
    expect(fixture.nativeElement.textContent).toContain(
      'Orientación fitness; no sustituye diagnóstico ni atención médica profesional.',
    );
  });

  it('hides rag metadata when rag is disabled', async () => {
    const { fixture } = await setup(false);
    fixture.detectChanges();
    fixture.componentInstance.selectConversation({
      id: 7,
      title: 'Hoy',
      createdAt: '2026-07-13T08:00:00Z',
    });
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).not.toContain('Basada en tus fuentes');
    expect(fixture.nativeElement.textContent).not.toContain('Detalles técnicos');
  });

  it('sends the exact confirmation phrases from the last pending estimate', async () => {
    const { fixture, chatService } = await setup(true);
    fixture.detectChanges();
    fixture.componentInstance.activeConv.set({
      id: 7,
      title: 'Hoy',
      createdAt: '2026-07-13T08:00:00Z',
    });
    fixture.componentInstance.messages.set([assistantEstimateMessage()]);
    chatService.sendMessage.mockReturnValue(
      of({
        id: 12,
        role: 'assistant',
        content: 'Registrado.',
        createdAt: '2026-07-13T09:31:00Z',
      }),
    );
    fixture.detectChanges();

    const [register] = Array.from(
      fixture.nativeElement.querySelectorAll(
        '.hitl-actions button',
      ) as NodeListOf<HTMLButtonElement>,
    );
    register.click();
    fixture.detectChanges();

    expect(chatService.sendMessage).toHaveBeenCalledWith(7, 'sí, regístralo');

    fixture.componentInstance.messages.set([assistantEstimateMessage()]);
    fixture.componentInstance.sending.set(false);
    fixture.detectChanges();

    const buttons = Array.from(
      fixture.nativeElement.querySelectorAll(
        '.hitl-actions button',
      ) as NodeListOf<HTMLButtonElement>,
    );
    buttons[1].click();

    expect(chatService.sendMessage).toHaveBeenCalledWith(7, 'descarta');
  });
});
