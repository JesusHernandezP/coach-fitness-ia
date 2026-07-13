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
  styles: [
    `
      .citation-rail {
        list-style: none;
        display: grid;
        gap: 0.55rem;
        margin: 0.8rem 0 0;
        padding: 0;
      }
      button {
        width: 100%;
        text-align: left;
        border: 1px solid rgba(212, 178, 0, 0.12);
        background: rgba(255, 255, 255, 0.02);
        color: #ddd;
        border-radius: 12px;
        padding: 0.55rem 0.7rem;
        cursor: pointer;
      }
      div[role='region'] {
        margin-top: 0.35rem;
        padding: 0.65rem 0.75rem;
        border-radius: 10px;
        background: rgba(255, 255, 255, 0.03);
        color: #bbb;
        line-height: 1.5;
        font-size: 0.82rem;
      }
    `,
  ],
})
export class CitationRailComponent {
  readonly citations = input.required<readonly ChatCitation[]>();
  readonly expandedSourceId = signal<string | null>(null);

  toggle(sourceId: string): void {
    this.expandedSourceId.update((current) => (current === sourceId ? null : sourceId));
  }
}
