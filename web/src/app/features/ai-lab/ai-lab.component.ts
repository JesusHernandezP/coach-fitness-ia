import { Component, OnInit, inject, signal } from '@angular/core';
import { finalize, switchMap } from 'rxjs';
import { ChatMessage, ChatService, RagEngine } from '../chat/chat.service';
import { KnowledgeDocument } from '../documents/document.models';
import { DocumentsService } from '../documents/documents.service';

@Component({
  selector: 'app-ai-lab',
  standalone: true,
  template: `
    <main class="lab">
      <header class="lab__header">
        <div>
          <p class="eyebrow">RAG CONSOLE / LIVE TRACE</p>
          <h1>AI Lab</h1>
          <p class="lede">Interroga la misma evidencia con el pipeline propio o con frameworks.</p>
        </div>
        <span class="status-dot">Sesión local</span>
      </header>

      <section class="evidence-line" aria-label="Flujo de evaluación">
        <span>01 fuente</span><i></i><span>02 motor</span><i></i><span>03 respuesta</span>
      </section>

      <div class="lab__grid">
        <section class="panel source-panel">
          <div class="panel__heading">
            <span>Fuente documental</span><small>{{ documents().length }} archivos</small>
          </div>
          <label class="upload" for="lab-pdf">
            <strong>{{ uploading() ? 'Procesando PDF…' : 'Cargar PDF de prueba' }}</strong>
            <span>OCR compartido · máximo 15 MB</span>
          </label>
          <input id="lab-pdf" type="file" accept="application/pdf" (change)="upload($event)" />
          <div class="document-list">
            @for (document of documents(); track document.id) {
              <article class="document-row">
                <div>
                  <strong>{{ document.fileName }}</strong
                  ><span>{{ document.status }}</span>
                </div>
                <dl>
                  <div>
                    <dt>pág.</dt>
                    <dd>{{ document.pageCount }}</dd>
                  </div>
                  <div>
                    <dt>OCR</dt>
                    <dd>{{ document.ocrPageCount }}</dd>
                  </div>
                  <div>
                    <dt>chunks</dt>
                    <dd>{{ document.chunkCount }}</dd>
                  </div>
                </dl>
              </article>
            } @empty {
              <p class="empty">Carga una fuente para iniciar una comparación reproducible.</p>
            }
          </div>
        </section>

        <section class="panel query-panel">
          <div class="panel__heading">
            <span>Motor y consulta</span><small>mismo contrato HTTP</small>
          </div>
          <fieldset class="engine-switch">
            <legend>Motor RAG</legend>
            <button
              type="button"
              [class.active]="engine() === 'custom'"
              (click)="engine.set('custom')"
            >
              custom <small>pipeline propio</small>
            </button>
            <button
              type="button"
              [class.active]="engine() === 'framework'"
              (click)="engine.set('framework')"
            >
              framework <small>LlamaIndex + LangChain</small>
            </button>
          </fieldset>
          <label for="lab-question">Pregunta grounded</label>
          <textarea
            id="lab-question"
            [value]="question()"
            (input)="question.set($any($event.target).value)"
            placeholder="¿Cómo debería repartir la proteína durante el día?"
          ></textarea>
          <button
            class="run"
            type="button"
            [disabled]="running() || !question().trim()"
            (click)="run()"
          >
            {{ running() ? 'Ejecutando trace…' : 'Ejecutar consulta' }}
          </button>
          @if (error()) {
            <p class="error" aria-live="polite">{{ error() }}</p>
          }
        </section>
      </div>

      @if (result(); as answer) {
        <section class="result">
          <div class="metrics">
            <div>
              <span>motor</span><strong>{{ answer.ragEngine ?? engine() }}</strong>
            </div>
            <div>
              <span>retrieval</span><strong>{{ answer.retrievalMode ?? '—' }}</strong>
            </div>
            <div>
              <span>latencia</span><strong>{{ answer.latencyMs ?? 0 }} ms</strong>
            </div>
            <div>
              <span>chunks</span><strong>{{ answer.retrievedChunkCount ?? 0 }}</strong>
            </div>
            <div>
              <span>citas</span><strong>{{ answer.citations?.length ?? 0 }}</strong>
            </div>
          </div>
          <div class="result__body">
            <article class="answer">
              <p class="eyebrow">GROUNDED ANSWER</p>
              <h2>{{ answer.content }}</h2>
              <span class="grounding">{{ answer.groundingStatus }}</span>
            </article>
            <aside class="retrieval">
              <p class="eyebrow">RETRIEVAL INSPECTOR</p>
              @for (citation of answer.citations ?? []; track citation.sourceId) {
                <article class="hit">
                  <div>
                    <strong>[{{ citation.sourceId }}]</strong
                    ><span>{{ citation.score.toFixed(3) }}</span>
                  </div>
                  <p>{{ citation.fileName }} · pág. {{ citation.page }}</p>
                  <blockquote>{{ citation.snippet }}</blockquote>
                </article>
              } @empty {
                <p class="empty">La respuesta no devolvió evidencia citable.</p>
              }
            </aside>
          </div>
        </section>
      }
    </main>
  `,
  styles: [
    `
      :host {
        display: block;
        max-width: 1180px;
        margin: 0 auto;
      }
      .lab {
        display: grid;
        gap: 1.25rem;
      }
      .lab__header {
        display: flex;
        justify-content: space-between;
        gap: 2rem;
        align-items: end;
      }
      h1 {
        font-size: clamp(2.4rem, 6vw, 4.6rem);
        line-height: 0.88;
        letter-spacing: -0.06em;
      }
      .eyebrow,
      .panel__heading,
      dt {
        color: var(--accent);
        font:
          700 0.68rem/1.2 ui-monospace,
          monospace;
        letter-spacing: 0.12em;
      }
      .lede,
      .empty {
        color: var(--text-muted);
        margin-top: 0.65rem;
      }
      .status-dot {
        color: #b9d6b1;
        font:
          600 0.75rem ui-monospace,
          monospace;
      }
      .status-dot::before {
        content: '';
        display: inline-block;
        width: 7px;
        height: 7px;
        margin-right: 0.5rem;
        border-radius: 50%;
        background: #7ea873;
      }
      .evidence-line {
        display: grid;
        grid-template-columns: auto 1fr auto 1fr auto;
        align-items: center;
        gap: 0.75rem;
        color: var(--text-muted);
        font:
          600 0.66rem ui-monospace,
          monospace;
        text-transform: uppercase;
      }
      .evidence-line i {
        height: 1px;
        background: linear-gradient(90deg, var(--accent), var(--border));
      }
      .lab__grid {
        display: grid;
        grid-template-columns: 0.9fr 1.1fr;
        gap: 1rem;
      }
      .panel,
      .result {
        border: 1px solid var(--border);
        background: var(--surface);
        border-radius: var(--radius);
        overflow: hidden;
      }
      .panel {
        padding: 1.25rem;
      }
      .panel__heading {
        display: flex;
        justify-content: space-between;
        padding-bottom: 1rem;
        border-bottom: 1px solid var(--border);
      }
      .panel__heading small {
        color: var(--text-muted);
        letter-spacing: 0;
        text-transform: none;
      }
      #lab-pdf {
        position: absolute;
        inline-size: 1px;
        block-size: 1px;
        opacity: 0;
      }
      .upload {
        display: grid;
        gap: 0.25rem;
        margin: 1rem 0;
        padding: 1.1rem;
        border: 1px dashed #655b27;
        background: #201e13;
        cursor: pointer;
      }
      .upload span,
      .document-row span {
        color: var(--text-muted);
        font-size: 0.78rem;
      }
      .document-row {
        display: flex;
        justify-content: space-between;
        gap: 1rem;
        padding: 0.9rem 0;
        border-top: 1px solid var(--border);
      }
      .document-row > div {
        display: grid;
      }
      dl {
        display: flex;
        gap: 1rem;
      }
      dl div {
        text-align: right;
      }
      dd {
        font-weight: 700;
      }
      .engine-switch {
        display: grid;
        grid-template-columns: 1fr 1fr;
        gap: 0.5rem;
        border: 0;
        margin: 1rem 0;
      }
      legend,
      label[for='lab-question'] {
        color: var(--text-muted);
        font-size: 0.75rem;
        margin-bottom: 0.45rem;
      }
      .engine-switch button {
        display: grid;
        gap: 0.25rem;
        text-align: left;
        padding: 0.85rem;
        color: var(--text);
        background: var(--surface2);
        border: 1px solid var(--border);
        border-radius: 8px;
        cursor: pointer;
      }
      .engine-switch button.active {
        border-color: var(--accent);
        box-shadow: inset 3px 0 var(--accent);
      }
      .engine-switch small {
        color: var(--text-muted);
      }
      textarea {
        width: 100%;
        min-height: 118px;
        resize: vertical;
        padding: 0.9rem;
        color: var(--text);
        background: #111;
        border: 1px solid var(--border);
        border-radius: 8px;
        font: inherit;
      }
      textarea:focus,
      button:focus-visible,
      .upload:focus-within {
        outline: 2px solid var(--accent);
        outline-offset: 2px;
      }
      .run {
        width: 100%;
        margin-top: 0.75rem;
        padding: 0.8rem;
        border: 0;
        border-radius: 8px;
        background: var(--accent);
        color: #080808;
        font-weight: 800;
        cursor: pointer;
      }
      .run:disabled {
        opacity: 0.45;
        cursor: not-allowed;
      }
      .error {
        color: var(--danger);
        margin-top: 0.75rem;
      }
      .metrics {
        display: grid;
        grid-template-columns: repeat(5, 1fr);
        background: #111;
        border-bottom: 1px solid var(--border);
      }
      .metrics div {
        display: grid;
        gap: 0.2rem;
        padding: 0.9rem 1rem;
        border-right: 1px solid var(--border);
      }
      .metrics span {
        color: var(--text-muted);
        font:
          0.65rem ui-monospace,
          monospace;
        text-transform: uppercase;
      }
      .metrics strong {
        color: var(--accent);
        font-family: ui-monospace, monospace;
      }
      .result__body {
        display: grid;
        grid-template-columns: 1.2fr 0.8fr;
      }
      .answer,
      .retrieval {
        padding: 1.35rem;
      }
      .answer {
        border-right: 1px solid var(--border);
      }
      .answer h2 {
        margin: 1.25rem 0;
        font-size: 1.35rem;
        line-height: 1.55;
      }
      .grounding {
        display: inline-block;
        color: #b9d6b1;
        border: 1px solid #40513c;
        padding: 0.3rem 0.5rem;
        font:
          700 0.65rem ui-monospace,
          monospace;
      }
      .hit {
        margin-top: 1rem;
        padding-top: 1rem;
        border-top: 1px solid var(--border);
      }
      .hit div {
        display: flex;
        justify-content: space-between;
        color: var(--accent);
        font-family: ui-monospace, monospace;
      }
      .hit p {
        margin: 0.35rem 0;
        color: var(--text-muted);
        font-size: 0.78rem;
      }
      blockquote {
        color: #d2d2d2;
        font-size: 0.84rem;
      }
      @media (max-width: 800px) {
        .lab__grid,
        .result__body {
          grid-template-columns: 1fr;
        }
        .answer {
          border-right: 0;
          border-bottom: 1px solid var(--border);
        }
        .metrics {
          grid-template-columns: repeat(2, 1fr);
        }
        .lab__header {
          align-items: start;
          flex-direction: column;
        }
      }
      @media (prefers-reduced-motion: reduce) {
        * {
          scroll-behavior: auto !important;
        }
      }
    `,
  ],
})
export class AiLabComponent implements OnInit {
  private readonly chat = inject(ChatService);
  private readonly documentsService = inject(DocumentsService);

  readonly engine = signal<RagEngine>('custom');
  readonly question = signal('');
  readonly documents = signal<KnowledgeDocument[]>([]);
  readonly result = signal<ChatMessage | null>(null);
  readonly running = signal(false);
  readonly uploading = signal(false);
  readonly error = signal('');
  private conversationId: number | null = null;

  ngOnInit(): void {
    this.documentsService.listDocuments().subscribe({ next: (items) => this.documents.set(items) });
    this.chat
      .getConversations()
      .pipe(switchMap((items) => (items.length ? [items[0]] : this.chat.createConversation())))
      .subscribe({ next: (conversation) => (this.conversationId = conversation.id) });
  }

  run(): void {
    const question = this.question().trim();
    if (!question || this.conversationId === null) return;
    this.running.set(true);
    this.error.set('');
    this.chat
      .sendMessage(this.conversationId, question, this.engine())
      .pipe(finalize(() => this.running.set(false)))
      .subscribe({
        next: (answer) => this.result.set(answer),
        error: () => this.error.set('No se pudo ejecutar la consulta. Revisa el servicio RAG.'),
      });
  }

  upload(event: Event): void {
    const file = (event.target as HTMLInputElement).files?.[0];
    if (!file) return;
    this.uploading.set(true);
    this.error.set('');
    this.documentsService
      .upload(file)
      .pipe(finalize(() => this.uploading.set(false)))
      .subscribe({
        next: (document) =>
          this.documents.update((items) => [
            document,
            ...items.filter((item) => item.id !== document.id),
          ]),
        error: () => this.error.set('No se pudo procesar el PDF. Verifica el formato y el tamaño.'),
      });
  }
}
