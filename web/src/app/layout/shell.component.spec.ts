import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ShellComponent } from './shell.component';
import { RAG_ENABLED } from '../core/features/rag-feature.token';

describe('ShellComponent', () => {
  async function render(ragEnabled: boolean) {
    await TestBed.configureTestingModule({
      imports: [ShellComponent],
      providers: [
        provideRouter([]),
        { provide: RAG_ENABLED, useValue: ragEnabled },
      ],
    }).compileComponents();

    return TestBed.createComponent(ShellComponent);
  }

  it('shows Fuentes links in sidebar and drawer when RAG is enabled', async () => {
    const fixture = await render(true);
    fixture.componentInstance.menuOpen.set(true);
    fixture.detectChanges();

    const links = Array.from(
      fixture.nativeElement.querySelectorAll('a') as NodeListOf<HTMLAnchorElement>,
    )
      .map(node => node.textContent?.trim())
      .filter((label): label is string => !!label);

    expect(links.filter(label => label === 'Fuentes')).toHaveLength(2);
  });

  it('hides Fuentes links when RAG is disabled', async () => {
    const fixture = await render(false);
    fixture.componentInstance.menuOpen.set(true);
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).not.toContain('Fuentes');
  });
});
