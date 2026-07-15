import { TestBed } from '@angular/core/testing';
import { CitationRailComponent } from './citation-rail.component';

const CITATIONS = [
  {
    documentId: 'doc-1',
    fileName: 'guia.pdf',
    page: 12,
    chunkId: 81,
    sourceId: 'S1',
    snippet: 'Distribuya la ingesta',
    score: 0.03,
  },
  {
    documentId: 'doc-1',
    fileName: 'guia.pdf',
    page: 15,
    chunkId: 82,
    sourceId: 'S2',
    snippet: 'Priorice proteína magra',
    score: 0.04,
  },
];

describe('CitationRailComponent', () => {
  it('renders citations and toggles one snippet at a time', async () => {
    await TestBed.configureTestingModule({
      imports: [CitationRailComponent],
    }).compileComponents();

    const fixture = TestBed.createComponent(CitationRailComponent);
    fixture.componentRef.setInput('citations', CITATIONS);
    fixture.detectChanges();

    const labels = Array.from(
      fixture.nativeElement.querySelectorAll('button') as NodeListOf<HTMLButtonElement>,
    ).map((button) => button.textContent?.trim());

    expect(labels).toEqual(['[S1] guia.pdf · p. 12', '[S2] guia.pdf · p. 15']);

    const [first, second] = fixture.nativeElement.querySelectorAll(
      'button',
    ) as NodeListOf<HTMLButtonElement>;
    first.click();
    fixture.detectChanges();

    expect(first.getAttribute('aria-expanded')).toBe('true');
    expect(fixture.nativeElement.textContent).toContain('Distribuya la ingesta');
    expect(second.getAttribute('aria-expanded')).toBe('false');
  });
});
