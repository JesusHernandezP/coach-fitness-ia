# Angular RAG Experience Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Añadir a Angular una página protegida `Fuentes`, upload profesional, estados accesibles, citas/grounding persistentes en chat y botones HITL, ocultando completamente la función en el build productivo actual.

**Architecture:** Un token inyectable `RAG_ENABLED` centraliza el feature flag y permite probar guard, navegación y chat. La feature `documents` posee transporte/upload/listado; componentes pequeños `GroundingBadge` y `CitationRail` evitan seguir agrandando el componente de chat de 600 líneas.

**Tech Stack:** Angular 21.2 standalone, TypeScript 5.9, signals, RxJS 7.8, HttpClient, Vitest 4, jsdom y Prettier 3.8.

## Global Constraints

- Angular nunca llama a Python; todos los URLs parten de `${environment.apiUrl}` y pasan por el interceptor JWT actual.
- Ruta exacta `/documents`, etiqueta visible `Fuentes`.
- `ragEnabled=true` solo en desarrollo y `false` en `environment.prod.ts`.
- Con flag false: no enlaces, el guard redirige a `/dashboard`, no se carga el componente lazy y el chat oculta metadata RAG.
- PDF máximo 15 MB; no fijar manualmente `Content-Type` al enviar `FormData`.
- `documentId` es UUID string; páginas son 1-based.
- `GROUNDED` muestra citas; `GENERAL_FALLBACK` muestra aviso sin citas; metadata omitida conserva render legacy.
- El request chat sigue siendo `{content}`.
- Usar controles nativos accesibles, `aria-live`, `aria-expanded`, focus visible y tema existente negro/grafito/oro.
- No tocar Android, cloud ni URL API productiva.

---

## Mapa de archivos

**Create:**

```text
web/src/app/core/features/
├── rag-feature.token.ts
├── rag-feature.guard.ts
└── rag-feature.guard.spec.ts

web/src/app/features/documents/
├── document.models.ts
├── documents.service.ts
├── documents.service.spec.ts
├── document-upload.component.ts
├── document-upload.component.spec.ts
├── documents.component.ts
└── documents.component.spec.ts

web/src/app/features/chat/
├── grounding-badge.component.ts
├── grounding-badge.component.spec.ts
├── citation-rail.component.ts
├── citation-rail.component.spec.ts
├── chat.service.spec.ts
└── chat.component.spec.ts

web/src/app/layout/shell.component.spec.ts
web/src/environments/environment.prod.spec.ts
```

**Modify:**

- `web/src/environments/{environment,environment.prod}.ts`
- `web/src/app/app.config.ts`
- `web/src/app/app.routes.ts`
- `web/src/app/layout/shell.component.ts`
- `web/src/app/features/chat/{chat.service,chat.component}.ts`
- `web/src/app/app.spec.ts`
- `web/package.json`
- `.github/workflows/web-ci.yml`

## Contratos TypeScript

```typescript
export type DocumentStatus = 'PROCESSING' | 'READY' | 'FAILED';
export type GroundingStatus = 'GROUNDED' | 'GENERAL_FALLBACK';

export interface KnowledgeStatus {
  enabled: boolean;
  available: boolean;
}

export interface KnowledgeDocument {
  id: string;
  fileName: string;
  status: DocumentStatus;
  pageCount: number;
  ocrPageCount: number;
  chunkCount: number;
  createdAt: string;
}

export interface ChatCitation {
  documentId: string;
  fileName: string;
  page: number;
  chunkId: number;
  sourceId: string;
  snippet: string;
  score: number;
}

export interface ChatMessage {
  id: number;
  role: 'user' | 'assistant';
  content: string;
  createdAt: string;
  groundingStatus?: GroundingStatus | null;
  citations?: ChatCitation[];
  traceId?: string | null;
  latencyMs?: number | null;
  promptVersion?: string | null;
  model?: string | null;
}
```

### Task A1: Reparar baseline y cerrar el feature flag de producción

**Files:**

- Modify: `web/src/app/app.spec.ts`
- Modify: `web/src/environments/{environment,environment.prod}.ts`
- Create: `web/src/environments/environment.prod.spec.ts`
- Create: `web/src/app/core/features/{rag-feature.token,rag-feature.guard,rag-feature.guard.spec}.ts`
- Create: `web/src/app/features/documents/documents.component.ts` — stub standalone para que la ruta lazy compile; A3 lo sustituye por la página completa.
- Modify: `web/src/app/app.config.ts`
- Modify: `web/src/app/app.routes.ts:5-28`
- Modify: `web/src/app/layout/shell.component.ts:1-45`
- Create: `web/src/app/layout/shell.component.spec.ts`

**Interfaces:**

- Produces: token `RAG_ENABLED`, `ragFeatureGuard`, ruta lazy y navegación condicional.

- [ ] **Step 1: Corregir primero el test residual de Angular starter**

Sustituir `should render title` por:

```typescript
it('should host the application router', async () => {
  const fixture = TestBed.createComponent(App);
  await fixture.whenStable();
  expect(fixture.nativeElement.querySelector('router-outlet')).not.toBeNull();
});
```

- [ ] **Step 2: Ejecutar baseline reparado**

```powershell
Push-Location web
npm test -- --watch=false --include src/app/app.spec.ts
Pop-Location
```

Expected: 2 tests PASS.

- [ ] **Step 3: Escribir tests RED del flag/guard/nav**

```typescript
it('allows matching when RAG is enabled', () => {
  TestBed.overrideProvider(RAG_ENABLED, { useValue: true });
  const result = TestBed.runInInjectionContext(() => ragFeatureGuard({} as Route, []));
  expect(result).toBe(true);
});

it('redirects direct access when RAG is disabled', () => {
  TestBed.overrideProvider(RAG_ENABLED, { useValue: false });
  const result = TestBed.runInInjectionContext(() => ragFeatureGuard({} as Route, []));
  expect(router.serializeUrl(result as UrlTree)).toBe('/dashboard');
});
```

El shell spec crea el componente con token true/false y exige dos enlaces `Fuentes` (sidebar + drawer template) o cero. `environment.prod.spec.ts` importa directamente `environment.prod` y exige `ragEnabled === false`.

- [ ] **Step 4: Ejecutar RED**

```powershell
Push-Location web
npm test -- --watch=false --include src/app/core/features --include src/app/layout --include src/environments/environment.prod.spec.ts
Pop-Location
```

- [ ] **Step 5: Implementar token, guard y environments**

```typescript
// rag-feature.token.ts
export const RAG_ENABLED = new InjectionToken<boolean>('RAG_ENABLED');

// rag-feature.guard.ts
export const ragFeatureGuard: CanMatchFn = () =>
  inject(RAG_ENABLED) ? true : inject(Router).createUrlTree(['/dashboard']);
```

Añadir `ragEnabled: true` a `environment.ts`, `ragEnabled: false` a `environment.prod.ts`, y en `app.config.ts`:

```typescript
{ provide: RAG_ENABLED, useValue: environment.ragEnabled },
```

Añadir como child protegido:

```typescript
{
  path: 'documents',
  canMatch: [ragFeatureGuard],
  loadComponent: () =>
    import('./features/documents/documents.component').then(m => m.DocumentsComponent),
},
```

Crear inicialmente el target lazy:

```typescript
@Component({
  selector: 'app-documents',
  standalone: true,
  template: '<h1>Fuentes</h1>',
})
export class DocumentsComponent {}
```

En `ShellComponent`, inyectar `readonly ragEnabled = inject(RAG_ENABLED);` y añadir exactamente los dos enlaces protegidos:

```html
@if (ragEnabled) {
  <a routerLink="/documents" routerLinkActive="active" class="nav-item">Fuentes</a>
}

@if (ragEnabled) {
  <a routerLink="/documents" routerLinkActive="active" class="drawer-item" (click)="closeMenu()">Fuentes</a>
}
```

- [ ] **Step 6: Ejecutar GREEN y commit**

```powershell
Push-Location web
npm test -- --watch=false --include src/app/app.spec.ts --include src/app/core/features --include src/app/layout --include src/environments/environment.prod.spec.ts
Pop-Location
git add web/src/app/app.spec.ts web/src/environments web/src/app/core/features web/src/app/features/documents/documents.component.ts web/src/app/app.config.ts web/src/app/app.routes.ts web/src/app/layout
git commit -m "feat(web): gate document grounding behind a feature flag"
```

### Task A2: Modelos y transporte documental

**Files:**

- Create: `web/src/app/features/documents/document.models.ts`
- Create: `web/src/app/features/documents/documents.service.ts`
- Create: `web/src/app/features/documents/documents.service.spec.ts`

**Interfaces:**

- Produces: `status()`, `listDocuments()`, `upload(file)`.

- [ ] **Step 1: Escribir tests HTTP RED**

```typescript
it('loads status and user documents from exact endpoints', () => {
  service.status().subscribe(value => expect(value.enabled).toBe(true));
  http.expectOne(`${environment.apiUrl}/knowledge/status`).flush({ enabled: true, available: true });

  service.listDocuments().subscribe(value => expect(value[0].id).toBe(DOCUMENT_ID));
  http.expectOne(`${environment.apiUrl}/knowledge/documents`).flush([DOCUMENT_READY]);
});

it('uploads the PDF as multipart field file without setting content type', () => {
  const file = new File(['%PDF-1.7'], 'guide.pdf', { type: 'application/pdf' });
  service.upload(file).subscribe();
  const request = http.expectOne(`${environment.apiUrl}/knowledge/documents`);
  expect(request.request.method).toBe('POST');
  expect(request.request.body).toBeInstanceOf(FormData);
  expect((request.request.body as FormData).get('file')).toBe(file);
  expect(request.request.headers.has('Content-Type')).toBe(false);
  request.flush(DOCUMENT_READY);
});
```

- [ ] **Step 2: Ejecutar RED**

```powershell
Push-Location web
npm test -- --watch=false --include src/app/features/documents/documents.service.spec.ts
Pop-Location
```

- [ ] **Step 3: Implementar modelos y servicio**

```typescript
@Injectable({ providedIn: 'root' })
export class DocumentsService {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiUrl}/knowledge`;

  status() {
    return this.http.get<KnowledgeStatus>(`${this.base}/status`);
  }

  listDocuments() {
    return this.http.get<KnowledgeDocument[]>(`${this.base}/documents`);
  }

  upload(file: File) {
    const body = new FormData();
    body.append('file', file, file.name);
    return this.http.post<KnowledgeDocument>(`${this.base}/documents`, body);
  }
}
```

No añadir headers; `authInterceptor` añade JWT y el navegador genera boundary multipart.

- [ ] **Step 4: Ejecutar GREEN y commit**

```powershell
Push-Location web
npm test -- --watch=false --include src/app/features/documents/documents.service.spec.ts
Pop-Location
git add web/src/app/features/documents/document.models.ts web/src/app/features/documents/documents.service.ts web/src/app/features/documents/documents.service.spec.ts
git commit -m "feat(web): add private document transport"
```

### Task A3: Upload accesible y página Fuentes

**Files:**

- Create: `web/src/app/features/documents/document-upload.component.ts`
- Create: `web/src/app/features/documents/document-upload.component.spec.ts`
- Modify: `web/src/app/features/documents/documents.component.ts`
- Create: `web/src/app/features/documents/documents.component.spec.ts`

**Interfaces:**

- Consumes: `DocumentsService` A2.
- Produces: selección validada, lista/estado y feedback accesible.

- [ ] **Step 1: Escribir tests RED del uploader**

```typescript
it('emits a valid PDF at or below 15 MiB', () => {
  const file = new File(['%PDF-1.7'], 'guide.pdf', { type: 'application/pdf' });
  const emitted = vi.fn();
  fixture.componentInstance.fileSelected.subscribe(emitted);
  fixture.componentInstance.accept(file);
  expect(emitted).toHaveBeenCalledWith(file);
});

it.each([
  [new File(['x'], 'guide.txt', { type: 'text/plain' }), 'Selecciona un archivo PDF.'],
  [new File([new Uint8Array(15 * 1024 * 1024 + 1)], 'large.pdf', { type: 'application/pdf' }), 'El PDF supera 15 MB.'],
])('rejects invalid client files', (file, expected) => {
  fixture.componentInstance.accept(file);
  expect(fixture.nativeElement.textContent).toContain(expected);
});
```

También probar `uploading=true` deshabilita input/botón y `aria-live="polite"` anuncia error.

- [ ] **Step 2: Escribir tests RED de la página**

```typescript
it('renders ready document metrics', () => {
  service.status.mockReturnValue(of({ enabled: true, available: true }));
  service.listDocuments.mockReturnValue(of([DOCUMENT_READY]));
  fixture.detectChanges();
  expect(text()).toContain('Lista para el Coach');
  expect(text()).toContain('18 páginas');
  expect(text()).toContain('2 con OCR');
  expect(text()).toContain('64 fragmentos');
});

it('maps a 422 upload to an actionable error', () => {
  service.upload.mockReturnValue(throwError(() => ({ status: 422 })));
  fixture.componentInstance.upload(validPdf());
  expect(fixture.componentInstance.message()).toContain('No se pudo extraer texto');
});
```

Añadir loading, backend disabled/unavailable, 413, 503, los tres estados persistidos (`PROCESSING → Procesando`, `READY → Lista para el Coach`, `FAILED → No se pudo procesar`) y upload que inserta/reemplaza documento por ID.

- [ ] **Step 3: Ejecutar RED**

```powershell
Push-Location web
npm test -- --watch=false --include src/app/features/documents
Pop-Location
```

- [ ] **Step 4: Implementar uploader**

`DocumentUploadComponent` usa `<input type="file" accept="application/pdf,.pdf">`, label visible, ayuda `PDF · máximo 15 MB · 50 páginas`, output `fileSelected`, input `uploading` y una región `aria-live`. `accept(file)` exige extensión `.pdf`, MIME `application/pdf` o vacío para navegadores compatibles, y `file.size<=15*1024*1024`.

```typescript
import { Component, input, output, signal } from '@angular/core';

@Component({
  selector: 'app-document-upload',
  standalone: true,
  template: `
    <label for="knowledge-pdf">Añadir fuente PDF</label>
    <input
      id="knowledge-pdf"
      type="file"
      accept="application/pdf,.pdf"
      [disabled]="uploading()"
      (change)="selectFile($event)"
    />
    <p>PDF · máximo 15 MB · 50 páginas</p>
    <p aria-live="polite">{{ error() }}</p>
  `,
})
export class DocumentUploadComponent {
  readonly uploading = input(false);
  readonly fileSelected = output<File>();
  readonly error = signal('');

  selectFile(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.item(0);
    if (!file) return;
    const validationError = this.validate(file);
    this.error.set(validationError);
    if (validationError) {
      input.value = '';
      return;
    }
    this.fileSelected.emit(file);
  }

  private validate(file: File): string {
    if (!file.name.toLowerCase().endsWith('.pdf')) return 'Selecciona un archivo con extensión PDF.';
    if (file.type !== '' && file.type !== 'application/pdf') return 'El archivo debe ser un PDF.';
    if (file.size > 15 * 1024 * 1024) return 'El PDF supera 15 MB.';
    return '';
  }
}
```

- [ ] **Step 5: Implementar página**

`DocumentsComponent` usa signals:

```typescript
readonly status = signal<KnowledgeStatus | null>(null);
readonly documents = signal<KnowledgeDocument[]>([]);
readonly loading = signal(true);
readonly uploading = signal(false);
readonly message = signal('');
```

Al iniciar, solicitar status; solo listar si `enabled && available`. `upload(file)` muestra `Subiendo…`, llama servicio, hace upsert por UUID, muestra `Lista para el Coach` y mapea errores:

```typescript
const UPLOAD_ERRORS: Record<number, string> = {
  400: 'El archivo no es un PDF válido.',
  413: 'El PDF supera 15 MB.',
  422: 'No se pudo extraer texto del PDF, incluso usando OCR.',
  503: 'La base documental no está disponible ahora.',
};
```

La tarjeta muestra filename saneado, badge status, páginas, OCR, chunks y fecha. La página incluye el aviso `Tus fuentes personalizan la orientación fitness; no sustituyen diagnóstico ni consejo médico profesional.` No implementar drag/drop, visor, borrado, renombrado o carpetas.

- [ ] **Step 6: Ejecutar GREEN y commit**

```powershell
Push-Location web
npm test -- --watch=false --include src/app/features/documents
Pop-Location
git add web/src/app/features/documents
git commit -m "feat(web): add accessible knowledge sources page"
```

### Task A4: Grounding badge, rail de citas y detalles técnicos

**Files:**

- Modify: `web/src/app/features/chat/chat.service.ts:5-27`
- Create: `web/src/app/features/chat/chat.service.spec.ts`
- Create: `web/src/app/features/chat/{grounding-badge,citation-rail}.component.ts`
- Create: specs correspondientes.
- Modify: `web/src/app/features/chat/chat.component.ts:1-600`
- Create: `web/src/app/features/chat/chat.component.spec.ts`

**Interfaces:**

- Consumes: `MessageResponse` ampliado Spring.
- Produces: evidencia visual y metadata técnica sin revelar prompts.

- [ ] **Step 1: Escribir test RED del contrato chat**

```typescript
it('keeps the message request unchanged and accepts citations', () => {
  service.sendMessage(7, 'pregunta').subscribe(message => {
    expect(message.groundingStatus).toBe('GROUNDED');
    expect(message.citations?.[0].page).toBe(12);
  });
  const request = http.expectOne(`${environment.apiUrl}/chat/conversations/7/messages`);
  expect(request.request.body).toEqual({ content: 'pregunta' });
  request.flush(GROUNDED_MESSAGE);
});
```

Añadir historial legacy sin campos opcionales.

- [ ] **Step 2: Escribir tests RED de componentes pequeños**

Grounding badge:

```typescript
expect(renderBadge('GROUNDED')).toContain('Basada en tus fuentes');
expect(renderBadge('GENERAL_FALLBACK')).toContain('Respuesta general, no basada en tus fuentes');
```

Citation rail:

```typescript
expect(labels()).toEqual(['[S1] guia.pdf · p. 12', '[S2] guia.pdf · p. 15']);
clickCitation('S1');
expect(button('S1').getAttribute('aria-expanded')).toBe('true');
expect(text()).toContain('Distribuya la ingesta');
expect(button('S2').getAttribute('aria-expanded')).toBe('false');
```

- [ ] **Step 3: Ejecutar RED**

```powershell
Push-Location web
npm test -- --watch=false --include src/app/features/chat
Pop-Location
```

- [ ] **Step 4: Implementar tipos y componentes**

Extender `ChatMessage` con los campos opcionales definidos al inicio. `GroundingBadgeComponent` recibe `status` requerido y solo renderiza los dos estados públicos. `CitationRailComponent` recibe `citations`, usa `<ul>`, botones con `aria-expanded`, un único `expandedSourceId` signal y snippets en `<div role="region">`.

```typescript
import { Component, computed, input } from '@angular/core';
import { GroundingStatus } from './chat.service';

@Component({
  selector: 'app-grounding-badge',
  standalone: true,
  template: '<span class="grounding-badge">{{ label() }}</span>',
})
export class GroundingBadgeComponent {
  readonly status = input.required<GroundingStatus>();
  readonly label = computed(() =>
    this.status() === 'GROUNDED' ? 'Basado en tus fuentes' : 'Respuesta general',
  );
}
```

```typescript
import { Component, input, signal } from '@angular/core';
import { ChatCitation } from './chat.service';

@Component({
  selector: 'app-citation-rail',
  standalone: true,
  template: `
    <ul class="citation-rail" aria-label="Fuentes utilizadas">
      @for (citation of citations(); track citation.sourceId) {
        <li>
          <button
            type="button"
            [attr.aria-expanded]="expandedSourceId() === citation.sourceId"
            (click)="toggle(citation.sourceId)"
          >
            [{{ citation.sourceId }}] {{ citation.fileName }} · p. {{ citation.page }}
          </button>
          @if (expandedSourceId() === citation.sourceId) {
            <div role="region">{{ citation.snippet }}</div>
          }
        </li>
      }
    </ul>
  `,
})
export class CitationRailComponent {
  readonly citations = input.required<readonly ChatCitation[]>();
  readonly expandedSourceId = signal<string | null>(null);

  toggle(sourceId: string): void {
    this.expandedSourceId.update(current => (current === sourceId ? null : sourceId));
  }
}
```

- [ ] **Step 5: Integrar en cada bubble**

Inyectar `RAG_ENABLED`; importar ambos componentes. Después de `.bubble-text` y antes de timestamp:

```html
@if (ragEnabled && msg.role === 'assistant' && msg.groundingStatus) {
  <app-grounding-badge [status]="msg.groundingStatus" />
  @if (msg.groundingStatus === 'GROUNDED' && (msg.citations?.length ?? 0) > 0) {
    <app-citation-rail [citations]="msg.citations ?? []" />
  }
  @if (msg.traceId) {
    <details class="technical-details">
      <summary>Detalles técnicos</summary>
      <dl>
        <dt>Trace</dt><dd>{{ msg.traceId }}</dd>
        <dt>Latencia</dt><dd>{{ msg.latencyMs }} ms</dd>
        <dt>Modelo</dt><dd>{{ msg.model || 'fallback general' }}</dd>
        <dt>Prompt</dt><dd>{{ msg.promptVersion }}</dd>
      </dl>
    </details>
  }
}
```

No mostrar score en la UI principal. Mantener mensaje optimista sin metadata. Mantener visible al pie del panel el aviso `Orientación fitness; no sustituye diagnóstico ni atención médica profesional.` y cubrirlo en el component spec.

- [ ] **Step 6: Tests de integración y commit**

El component spec exige grounded+rail, general sin rail, legacy sin badge y flag false sin metadata.

```powershell
Push-Location web
npm test -- --watch=false --include src/app/features/chat
Pop-Location
git add web/src/app/features/chat
git commit -m "feat(web): render grounded chat citations"
```

### Task A5: Botones HITL, scripts CI y gate productivo

**Files:**

- Modify: `web/src/app/features/chat/chat.component.ts`
- Modify: `web/src/app/features/chat/chat.component.spec.ts`
- Modify: `web/package.json`
- Modify: `.github/workflows/web-ci.yml`

**Interfaces:**

- Produces: confirmación visual que reutiliza exactamente el protocolo textual existente y CI real.

- [ ] **Step 1: Escribir tests RED de shortcuts**

```typescript
it('sends the exact confirmation phrases from the last pending estimate', () => {
  component.messages.set([assistantEstimateMessage()]);
  fixture.detectChanges();
  click('Registrar');
  expect(service.sendMessage).toHaveBeenCalledWith(7, 'sí, regístralo');

  component.messages.set([assistantEstimateMessage()]);
  fixture.detectChanges();
  click('Descartar');
  expect(service.sendMessage).toHaveBeenCalledWith(7, 'descarta');
});
```

El card solo aparece si el último mensaje es assistant y contiene la invitación `si, registralo`; desaparece al añadir el mensaje optimista.

- [ ] **Step 2: Refactor mínimo de envío**

Extraer `sendText(content: string)` del cuerpo actual de `send()`. `send()` llama `sendText(this.inputText.trim())`; `sendPreset(text)` llama `sendText(text)`. No crear endpoints nuevos ni ejecutar una acción sin confirmación.

Renderizar botones `Registrar` primary y `Descartar` ghost, deshabilitados con `sending()` y con labels accesibles.

```typescript
send(): void {
  this.sendText(this.inputText.trim());
}

sendPreset(text: string): void {
  this.sendText(text);
}

private sendText(content: string): void {
  const conversation = this.activeConv();
  if (!content || !conversation || this.sending()) return;
  const optimistic: ChatMessage = {
    id: Date.now(),
    role: 'user',
    content,
    createdAt: new Date().toISOString(),
  };
  this.messages.update(messages => messages.concat(optimistic));
  this.inputText = '';
  this.sending.set(true);
  this.sendError.set('');
  this.shouldScroll = true;
  this.svc.sendMessage(conversation.id, content).subscribe({
    next: reply => {
      this.messages.update(messages => messages.concat(reply));
      this.sending.set(false);
      this.shouldScroll = true;
    },
    error: error => {
      this.sendError.set(
        error.status === 429
          ? 'Límite de mensajes alcanzado (20/hora). Espera un momento.'
          : 'Error al enviar. Intenta de nuevo.',
      );
      this.sending.set(false);
    },
  });
}
```

```html
<button type="button" class="action-primary" [disabled]="sending()" (click)="sendPreset('sí, regístralo')">
  Registrar
</button>
<button type="button" class="action-ghost" [disabled]="sending()" (click)="sendPreset('descarta')">
  Descartar
</button>
```

- [ ] **Step 3: Añadir scripts reales**

En `package.json`:

```json
"test:ci": "ng test --watch=false",
"format:check": "prettier --check src/app/core/features src/app/features/documents src/app/features/chat src/app/layout/shell.component.ts src/app/app.config.ts src/app/app.routes.ts src/app/app.spec.ts src/environments"
```

No anunciar ESLint: el repositorio no tiene `angular-eslint`; su incorporación queda fuera de este vertical.

- [ ] **Step 4: Corregir nombre del job CI con pasos reales**

En `.github/workflows/web-ci.yml`, después de `npm ci` y antes de build:

```yaml
- name: Unit tests
  working-directory: web
  run: npm run test:ci

- name: Format check
  working-directory: web
  run: npm run format:check
```

Renombrar job a `Test, Format & Build`; no añadir deploy.

- [ ] **Step 5: Verificación completa**

```powershell
Push-Location web
npm test -- --watch=false
npm run format:check
npm run build -- --configuration production
Pop-Location
rg -n "ragEnabled: false" web/src/environments/environment.prod.ts
rg -n -F "apiUrl: 'https://coach-fitness-ia.onrender.com/api/v1'" web/src/environments/environment.prod.ts
git diff --check
```

Las dos búsquedas confirman flag apagado y URL productiva intacta; `git diff --check` confirma un diff limpio.

- [ ] **Step 6: Commit**

```powershell
git add web/src/app/features/chat/chat.component.ts web/src/app/features/chat/chat.component.spec.ts web/package.json web/package-lock.json .github/workflows/web-ci.yml
git commit -m "test(web): verify RAG experience and HITL controls"
```
