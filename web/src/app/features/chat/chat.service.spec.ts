import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { ChatService } from './chat.service';

const GROUNDED_MESSAGE = {
  id: 12,
  role: 'assistant' as const,
  content: 'La guía recomienda repartir la proteína durante el día [S1].',
  createdAt: '2026-07-13T10:00:00Z',
  groundingStatus: 'GROUNDED',
  citations: [
    {
      documentId: '5d7a9fa4-bef7-4f7e-a88c-c5209862c942',
      fileName: 'guia-nutricional.pdf',
      page: 12,
      chunkId: 81,
      sourceId: 'S1',
      snippet: 'Distribuya la ingesta de proteína entre las comidas principales.',
      score: 0.031,
    },
  ],
  traceId: '1a42f2ca-1ea4-4b35-a78f-75927880c78c',
  latencyMs: 842,
  promptVersion: 'rag-answer-v1',
  model: 'llama-3.3-70b-versatile',
};

describe('ChatService', () => {
  let service: ChatService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });

    service = TestBed.inject(ChatService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it('keeps the message request unchanged and accepts citations', () => {
    service.sendMessage(7, 'pregunta').subscribe((message) => {
      expect(message.groundingStatus).toBe('GROUNDED');
      expect(message.citations?.[0].page).toBe(12);
    });

    const request = http.expectOne(`${environment.apiUrl}/chat/conversations/7/messages`);
    expect(request.request.body).toEqual({ content: 'pregunta' });
    request.flush(GROUNDED_MESSAGE);
  });

  it('keeps legacy history compatible when metadata is omitted', () => {
    service.getMessages(7).subscribe((messages) => {
      expect(messages[0].groundingStatus).toBeUndefined();
      expect(messages[0].citations).toBeUndefined();
    });

    http.expectOne(`${environment.apiUrl}/chat/conversations/7/messages`).flush([
      {
        id: 1,
        role: 'assistant',
        content: 'Respuesta legacy.',
        createdAt: '2026-07-13T09:00:00Z',
      },
    ]);
  });

  it('sends the selected rag engine when running an answer request', () => {
    service.sendMessage(1, 'proteína', 'framework').subscribe();

    const request = http.expectOne(`${environment.apiUrl}/chat/conversations/1/messages`);
    expect(request.request.body.ragEngine).toBe('framework');
    request.flush(GROUNDED_MESSAGE);
  });
});
