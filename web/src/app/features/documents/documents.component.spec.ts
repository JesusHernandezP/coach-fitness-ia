import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { DocumentsComponent } from './documents.component';
import { DocumentsService } from './documents.service';

const DOCUMENT_READY = {
  id: '5d7a9fa4-bef7-4f7e-a88c-c5209862c942',
  fileName: 'guia-nutricional.pdf',
  status: 'READY' as const,
  pageCount: 18,
  ocrPageCount: 2,
  chunkCount: 64,
  createdAt: '2026-07-13T10:00:00Z',
};

describe('DocumentsComponent', () => {
  async function setup(serviceOverrides?: Partial<DocumentsService>) {
    const service = {
      status: vi.fn().mockReturnValue(of({ enabled: true, available: true })),
      listDocuments: vi.fn().mockReturnValue(of([DOCUMENT_READY])),
      upload: vi.fn().mockReturnValue(of(DOCUMENT_READY)),
      ...serviceOverrides,
    };

    await TestBed.configureTestingModule({
      imports: [DocumentsComponent],
      providers: [{ provide: DocumentsService, useValue: service }],
    }).compileComponents();

    return {
      fixture: TestBed.createComponent(DocumentsComponent),
      service,
      text: () => TestBed.createComponent(DocumentsComponent).nativeElement.textContent as string,
    };
  }

  it('renders ready document metrics', async () => {
    const { fixture } = await setup();

    fixture.detectChanges();

    const text = fixture.nativeElement.textContent as string;
    expect(text).toContain('Lista para el Coach');
    expect(text).toContain('18 páginas');
    expect(text).toContain('2 con OCR');
    expect(text).toContain('64 fragmentos');
  });

  it('maps a 422 upload to an actionable error', async () => {
    const { fixture, service } = await setup({
      upload: vi.fn().mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 422 })),
      ),
    });
    fixture.detectChanges();

    fixture.componentInstance.upload(
      new File(['%PDF-1.7'], 'guide.pdf', { type: 'application/pdf' }),
    );

    expect(service.upload).toHaveBeenCalled();
    expect(fixture.componentInstance.message()).toContain('No se pudo extraer texto');
  });
});
