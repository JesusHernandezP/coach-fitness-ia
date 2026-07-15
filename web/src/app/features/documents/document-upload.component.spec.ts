import { TestBed } from '@angular/core/testing';
import { DocumentUploadComponent } from './document-upload.component';

describe('DocumentUploadComponent', () => {
  async function setup() {
    await TestBed.configureTestingModule({
      imports: [DocumentUploadComponent],
    }).compileComponents();

    return TestBed.createComponent(DocumentUploadComponent);
  }

  it('emits a valid PDF at or below 15 MiB', async () => {
    const fixture = await setup();
    const file = new File(['%PDF-1.7'], 'guide.pdf', { type: 'application/pdf' });
    const emitted = vi.fn();

    fixture.componentInstance.fileSelected.subscribe(emitted);
    fixture.componentInstance.accept(file);

    expect(emitted).toHaveBeenCalledWith(file);
  });

  it.each([
    [new File(['x'], 'guide.txt', { type: 'text/plain' }), 'Selecciona un archivo PDF.'],
    [
      new File([new Uint8Array(15 * 1024 * 1024 + 1)], 'large.pdf', { type: 'application/pdf' }),
      'El PDF supera 15 MB.',
    ],
  ])('rejects invalid client files', async (file: File, expected: string) => {
    const fixture = await setup();

    fixture.componentInstance.accept(file);
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain(expected);
  });

  it('disables controls while uploading and announces errors politely', async () => {
    const fixture = await setup();
    fixture.componentRef.setInput('uploading', true);
    fixture.componentInstance.accept(new File(['x'], 'guide.txt', { type: 'text/plain' }));
    fixture.detectChanges();

    const input: HTMLInputElement = fixture.nativeElement.querySelector('input');
    const button: HTMLButtonElement = fixture.nativeElement.querySelector('button');
    const message = fixture.nativeElement.querySelector('[aria-live="polite"]');

    expect(input.disabled).toBe(true);
    expect(button.disabled).toBe(true);
    expect(message?.textContent).toContain('Selecciona un archivo PDF.');
  });
});
