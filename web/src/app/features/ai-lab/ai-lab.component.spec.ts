import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { vi } from 'vitest';
import { ChatService } from '../chat/chat.service';
import { DocumentsService } from '../documents/documents.service';
import { AiLabComponent } from './ai-lab.component';

describe('AiLabComponent', () => {
  it('runs the selected engine and renders technical comparison fields', async () => {
    const chat = {
      getConversations: vi
        .fn()
        .mockReturnValue(of([{ id: 1, title: 'AI Lab', createdAt: '2026-07-15T10:00:00Z' }])),
      createConversation: vi.fn(),
      sendMessage: vi.fn().mockReturnValue(
        of({
          id: 2,
          role: 'assistant',
          content: 'Reparte la proteína [S1]',
          createdAt: '2026-07-15T10:01:00Z',
          groundingStatus: 'GROUNDED',
          ragEngine: 'framework',
          retrievalMode: 'llamaindex',
          retrievedChunkCount: 4,
          latencyMs: 125,
          citations: [
            {
              documentId: 'doc-1',
              fileName: 'guia.pdf',
              page: 2,
              chunkId: 7,
              sourceId: 'S1',
              snippet: 'Reparte la proteína durante el día.',
              score: 0.91,
            },
          ],
        }),
      ),
    };
    const documents = {
      listDocuments: vi.fn().mockReturnValue(of([])),
      upload: vi.fn(),
    };
    await TestBed.configureTestingModule({
      imports: [AiLabComponent],
      providers: [
        { provide: ChatService, useValue: chat },
        { provide: DocumentsService, useValue: documents },
      ],
    }).compileComponents();
    const fixture = TestBed.createComponent(AiLabComponent);
    fixture.detectChanges();

    fixture.componentInstance.engine.set('framework');
    fixture.componentInstance.question.set('¿Cómo reparto la proteína?');
    fixture.componentInstance.run();
    fixture.detectChanges();

    expect(chat.sendMessage).toHaveBeenCalledWith(1, '¿Cómo reparto la proteína?', 'framework');
    expect(fixture.nativeElement.textContent).toContain('llamaindex');
    expect(fixture.nativeElement.textContent).toContain('125 ms');
    expect(fixture.nativeElement.textContent).toContain('guia.pdf · pág. 2');
  });
});
