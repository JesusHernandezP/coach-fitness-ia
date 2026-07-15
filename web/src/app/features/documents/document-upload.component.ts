import { Component, input, output, signal } from '@angular/core';

const MAX_FILE_SIZE_BYTES = 15 * 1024 * 1024;

@Component({
  selector: 'app-document-upload',
  standalone: true,
  template: `
    <section class="upload-card">
      <div class="upload-copy">
        <p class="upload-eyebrow">Base documental privada</p>
        <h2>Añadir fuente PDF</h2>
        <p class="upload-help">PDF · máximo 15 MB · 50 páginas</p>
      </div>

      <div class="upload-actions">
        <label class="upload-button" for="knowledge-pdf" [class.is-disabled]="uploading()">
          Seleccionar PDF
        </label>
        <input
          id="knowledge-pdf"
          type="file"
          accept="application/pdf,.pdf"
          [disabled]="uploading()"
          (change)="selectFile($event)"
        />
        <button type="button" class="upload-cta" [disabled]="uploading()">
          {{ uploading() ? 'Subiendo…' : 'Listo para cargar' }}
        </button>
      </div>

      <p class="upload-status" aria-live="polite">{{ error() }}</p>
    </section>
  `,
  styles: [
    `
      .upload-card {
        display: grid;
        gap: 1rem;
        padding: 1.25rem;
        border: 1px solid rgba(212, 178, 0, 0.18);
        border-radius: 18px;
        background: linear-gradient(180deg, rgba(26, 26, 26, 0.96), rgba(15, 15, 15, 0.94));
      }
      .upload-eyebrow {
        margin: 0 0 0.35rem;
        color: #d4b200;
        text-transform: uppercase;
        letter-spacing: 0.16em;
        font-size: 0.68rem;
        font-weight: 700;
      }
      h2 {
        margin: 0;
        font-size: 1.3rem;
      }
      .upload-help,
      .upload-status {
        margin: 0;
        color: #a3a3a3;
        font-size: 0.92rem;
      }
      .upload-actions {
        display: flex;
        flex-wrap: wrap;
        gap: 0.75rem;
        align-items: center;
      }
      input[type='file'] {
        position: absolute;
        opacity: 0;
        pointer-events: none;
      }
      .upload-button,
      .upload-cta {
        border-radius: 999px;
        padding: 0.8rem 1.2rem;
        border: 1px solid rgba(212, 178, 0, 0.24);
        background: rgba(212, 178, 0, 0.08);
        color: #f4e7a1;
        cursor: pointer;
        font: inherit;
      }
      .upload-cta[disabled],
      .upload-button.is-disabled {
        opacity: 0.6;
        cursor: not-allowed;
      }
      .upload-status {
        min-height: 1.25rem;
        color: #f7b1b1;
      }
    `,
  ],
})
export class DocumentUploadComponent {
  readonly uploading = input(false);
  readonly fileSelected = output<File>();
  readonly error = signal('');

  selectFile(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.item(0);
    if (!file) {
      return;
    }

    const validationError = this.validate(file);
    this.error.set(validationError);
    if (validationError) {
      input.value = '';
      return;
    }

    this.fileSelected.emit(file);
  }

  accept(file: File): void {
    const validationError = this.validate(file);
    this.error.set(validationError);
    if (!validationError) {
      this.fileSelected.emit(file);
    }
  }

  private validate(file: File): string {
    const looksLikePdf =
      file.name.toLowerCase().endsWith('.pdf') &&
      (file.type === '' || file.type === 'application/pdf');

    if (!looksLikePdf) {
      return 'Selecciona un archivo PDF.';
    }

    if (file.size > MAX_FILE_SIZE_BYTES) {
      return 'El PDF supera 15 MB.';
    }

    return '';
  }
}
