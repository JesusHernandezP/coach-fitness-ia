import { Component, computed, input } from '@angular/core';
import { GroundingStatus } from './chat.service';

@Component({
  selector: 'app-grounding-badge',
  standalone: true,
  template: '<span class="grounding-badge">{{ label() }}</span>',
  styles: [
    `
      .grounding-badge {
        display: inline-flex;
        margin-top: 0.7rem;
        padding: 0.3rem 0.65rem;
        border-radius: 999px;
        background: rgba(212, 178, 0, 0.08);
        color: #f4e7a1;
        font-size: 0.74rem;
        font-weight: 600;
      }
    `,
  ],
})
export class GroundingBadgeComponent {
  readonly status = input.required<GroundingStatus>();
  readonly label = computed(() =>
    this.status() === 'GROUNDED'
      ? 'Basada en tus fuentes'
      : 'Respuesta general, no basada en tus fuentes',
  );
}
