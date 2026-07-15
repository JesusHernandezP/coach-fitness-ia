import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { DocumentsService } from './documents.service';

const DOCUMENT_ID = '5d7a9fa4-bef7-4f7e-a88c-c5209862c942';
const DOCUMENT_READY = {
  id: DOCUMENT_ID,
  fileName: 'guia-nutricional.pdf',
  status: 'READY' as const,
  pageCount: 18,
  ocrPageCount: 2,
  chunkCount: 64,
  createdAt: '2026-07-13T10:00:00Z',
};

describe('DocumentsService', () => {
  let service: DocumentsService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });

    service = TestBed.inject(DocumentsService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it('loads status and user documents from exact endpoints', () => {
    service.status().subscribe((value) => expect(value.enabled).toBe(true));
    http
      .expectOne(`${environment.apiUrl}/knowledge/status`)
      .flush({ enabled: true, available: true });

    service.listDocuments().subscribe((value) => expect(value[0].id).toBe(DOCUMENT_ID));
    http.expectOne(`${environment.apiUrl}/knowledge/documents`).flush([DOCUMENT_READY]);
  });

  it('uploads the PDF as multipart field file without setting content type', () => {
    const file = new File(['%PDF-1.7'], 'guide.pdf', { type: 'application/pdf' });

    service.upload(file).subscribe();

    const request = http.expectOne(`${environment.apiUrl}/knowledge/documents`);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toBeInstanceOf(FormData);
    const uploaded = (request.request.body as FormData).get('file');
    expect(uploaded).toBeInstanceOf(File);
    expect((uploaded as File).name).toBe(file.name);
    expect((uploaded as File).type).toBe(file.type);
    expect(request.request.headers.has('Content-Type')).toBe(false);
    request.flush(DOCUMENT_READY);
  });
});
