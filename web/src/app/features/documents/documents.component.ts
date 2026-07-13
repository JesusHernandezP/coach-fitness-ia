import { DatePipe } from '@angular/common';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { DocumentUploadComponent } from './document-upload.component';
import { KnowledgeDocument, KnowledgeStatus } from './document.models';
import { DocumentsService } from './documents.service';

const UPLOAD_ERRORS: Record<number, string> = {
  400: 'El archivo no es un PDF válido.',
  413: 'El PDF supera 15 MB.',
  422: 'No se pudo extraer texto del PDF, incluso usando OCR.',
  503: 'La base documental no está disponible ahora.',
};

@Component({
  selector: 'app-documents',
  standalone: true,
  imports: [DatePipe, DocumentUploadComponent],
  template: `
    <section class="documents-page">
      <header class="page-header">
        <div>
          <p class="eyebrow">Fuentes privadas</p>
          <h1>Documentación que aterriza el coach a tu contexto</h1>
          <p class="intro">
            Tus fuentes personalizan la orientación fitness; no sustituyen diagnóstico ni consejo
            médico profesional.
          </p>
        </div>
      </header>

      <app-document-upload [uploading]="uploading()" (fileSelected)="upload($event)" />

      @if (message()) {
        <p class="banner">{{ message() }}</p>
      }

      @if (loading()) {
        <p class="state-card">Cargando base documental…</p>
      } @else if (!status()?.enabled) {
        <p class="state-card">La base documental está desactivada en este entorno.</p>
      } @else if (!status()?.available) {
        <p class="state-card">La base documental no está disponible ahora.</p>
      } @else if (documents().length === 0) {
        <p class="state-card">Todavía no hay fuentes cargadas para tu coach.</p>
      } @else {
        <section class="documents-grid" aria-label="Fuentes cargadas">
          @for (document of documents(); track document.id) {
            <article class="document-card">
              <div class="document-top">
                <div>
                  <h2>{{ document.fileName }}</h2>
                  <p class="timestamp">{{ document.createdAt | date: 'd MMM y, HH:mm' }}</p>
                </div>
                <span class="status-pill" [attr.data-status]="document.status">
                  {{ statusLabel(document.status) }}
                </span>
              </div>

              <dl class="document-metrics">
                <div>
                  <dt>Páginas</dt>
                  <dd>{{ document.pageCount }}</dd>
                </div>
                <div>
                  <dt>OCR</dt>
                  <dd>{{ document.ocrPageCount }}</dd>
                </div>
                <div>
                  <dt>Fragmentos</dt>
                  <dd>{{ document.chunkCount }}</dd>
                </div>
              </dl>

              <p class="document-summary">
                {{ document.pageCount }} páginas · {{ document.ocrPageCount }} con OCR ·
                {{ document.chunkCount }} fragmentos
              </p>
            </article>
          }
        </section>
      }
    </section>
  `,
  styles: [
    `
      .documents-page {
        display: grid;
        gap: 1.5rem;
      }
      .page-header {
        display: flex;
        justify-content: space-between;
        gap: 1rem;
      }
      .eyebrow {
        margin: 0 0 0.5rem;
        text-transform: uppercase;
        letter-spacing: 0.16em;
        color: #d4b200;
        font-size: 0.72rem;
        font-weight: 700;
      }
      h1 {
        margin: 0;
        font-size: clamp(1.8rem, 4vw, 2.5rem);
      }
      .intro {
        margin: 0.75rem 0 0;
        color: #b3b3b3;
        max-width: 72ch;
        line-height: 1.6;
      }
      .banner,
      .state-card {
        margin: 0;
        padding: 0.95rem 1rem;
        border-radius: 14px;
        border: 1px solid rgba(212, 178, 0, 0.14);
        background: rgba(26, 26, 26, 0.94);
        color: #d8d8d8;
      }
      .documents-grid {
        display: grid;
        gap: 1rem;
        grid-template-columns: repeat(auto-fit, minmax(280px, 1fr));
      }
      .document-card {
        display: grid;
        gap: 1rem;
        padding: 1.25rem;
        border-radius: 20px;
        background: #1a1a1a;
        border: 1px solid rgba(255, 255, 255, 0.06);
        box-shadow: 0 20px 40px rgba(0, 0, 0, 0.18);
      }
      .document-top {
        display: flex;
        align-items: start;
        justify-content: space-between;
        gap: 0.75rem;
      }
      h2 {
        margin: 0;
        font-size: 1rem;
      }
      .timestamp,
      .document-summary {
        margin: 0.35rem 0 0;
        color: #9d9d9d;
      }
      .status-pill {
        border-radius: 999px;
        padding: 0.35rem 0.7rem;
        font-size: 0.78rem;
        font-weight: 700;
        background: rgba(212, 178, 0, 0.12);
        color: #f4e7a1;
        white-space: nowrap;
      }
      .status-pill[data-status='FAILED'] {
        background: rgba(224, 82, 82, 0.15);
        color: #ffb4b4;
      }
      .status-pill[data-status='PROCESSING'] {
        background: rgba(59, 130, 246, 0.15);
        color: #bfdbfe;
      }
      .document-metrics {
        display: grid;
        grid-template-columns: repeat(3, minmax(0, 1fr));
        gap: 0.75rem;
        margin: 0;
      }
      .document-metrics div {
        padding: 0.75rem;
        border-radius: 14px;
        background: #121212;
        border: 1px solid rgba(255, 255, 255, 0.05);
      }
      dt {
        color: #787878;
        font-size: 0.76rem;
      }
      dd {
        margin: 0.3rem 0 0;
        font-size: 1.15rem;
        font-weight: 700;
      }
    `,
  ],
})
export class DocumentsComponent implements OnInit {
  private readonly documentsService = inject(DocumentsService);

  readonly status = signal<KnowledgeStatus | null>(null);
  readonly documents = signal<KnowledgeDocument[]>([]);
  readonly loading = signal(true);
  readonly uploading = signal(false);
  readonly message = signal('');
  readonly canLoadDocuments = computed(() => {
    const current = this.status();
    return !!current?.enabled && !!current.available;
  });

  ngOnInit(): void {
    this.documentsService.status().subscribe({
      next: (status) => {
        this.status.set(status);
        if (status.enabled && status.available) {
          this.loadDocuments();
          return;
        }

        this.loading.set(false);
      },
      error: () => {
        this.status.set({ enabled: false, available: false });
        this.loading.set(false);
      },
    });
  }

  upload(file: File): void {
    this.uploading.set(true);
    this.message.set('Subiendo…');

    this.documentsService.upload(file).subscribe({
      next: (document) => {
        this.documents.update((current) => this.upsertDocument(current, document));
        this.uploading.set(false);
        this.message.set(`Lista para el Coach: ${document.fileName}`);
      },
      error: (error: HttpErrorResponse) => {
        this.uploading.set(false);
        this.message.set(UPLOAD_ERRORS[error.status] ?? 'No se pudo subir la fuente ahora mismo.');
      },
    });
  }

  statusLabel(status: KnowledgeDocument['status']): string {
    if (status === 'READY') return 'Lista para el Coach';
    if (status === 'FAILED') return 'No se pudo procesar';
    return 'Procesando';
  }

  private loadDocuments(): void {
    this.documentsService.listDocuments().subscribe({
      next: (documents) => {
        this.documents.set(documents);
        this.loading.set(false);
      },
      error: () => {
        this.message.set('No se pudieron recuperar tus fuentes ahora mismo.');
        this.loading.set(false);
      },
    });
  }

  private upsertDocument(
    current: KnowledgeDocument[],
    incoming: KnowledgeDocument,
  ): KnowledgeDocument[] {
    const index = current.findIndex((document) => document.id === incoming.id);
    if (index === -1) {
      return [incoming, ...current];
    }

    return current.map((document) => (document.id === incoming.id ? incoming : document));
  }
}
