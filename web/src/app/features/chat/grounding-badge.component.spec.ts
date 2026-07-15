import { TestBed } from '@angular/core/testing';
import { GroundingBadgeComponent } from './grounding-badge.component';

describe('GroundingBadgeComponent', () => {
  async function render(status: 'GROUNDED' | 'GENERAL_FALLBACK') {
    await TestBed.configureTestingModule({
      imports: [GroundingBadgeComponent],
    }).compileComponents();

    const fixture = TestBed.createComponent(GroundingBadgeComponent);
    fixture.componentRef.setInput('status', status);
    fixture.detectChanges();
    return fixture.nativeElement.textContent as string;
  }

  it('renders the public label for grounded answers', async () => {
    await expect(render('GROUNDED')).resolves.toContain('Basada en tus fuentes');
  });

  it('renders the public label for fallback answers', async () => {
    await expect(render('GENERAL_FALLBACK')).resolves.toContain(
      'Respuesta general, no basada en tus fuentes',
    );
  });
});
