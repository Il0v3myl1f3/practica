import { Component, computed, input, model } from '@angular/core';
import { IconComponent } from './icon.component';
import { ChevronLeft, ChevronRight } from './icons';

/** Rândurile paginii `page`. O pagină rămasă în afara listei (după filtrare) cade pe ultima. */
export function pageOf<T>(rows: T[], page: number, size: number): T[] {
  const p = clamp(page, rows.length, size);
  return rows.slice(p * size, p * size + size);
}

function clamp(page: number, total: number, size: number): number {
  return Math.min(page, Math.max(0, Math.ceil(total / size) - 1));
}

/** Bara de paginare MUD: "1–10 din 42 persoane" și numerele paginilor, cu "…" unde sar. */
@Component({
  selector: 'app-pager',
  standalone: true,
  imports: [IconComponent],
  host: { class: 'pager' },
  template: `
    <span>{{ label() }}</span>
    <div class="pager-items">
      <button type="button" class="pager-item" [disabled]="current() === 0" (click)="page.set(current() - 1)">
        <app-icon [icon]="I.ChevronLeft" [size]="16" />
      </button>
      @for (p of items(); track $index) {
        @if (p === '…') {
          <span class="pager-item" style="cursor: default">…</span>
        } @else {
          <button type="button" class="pager-item" [class.on]="p === current()" (click)="page.set(+p)">{{ +p + 1 }}</button>
        }
      }
      <button type="button" class="pager-item" [disabled]="current() >= count() - 1" (click)="page.set(current() + 1)">
        <app-icon [icon]="I.ChevronRight" [size]="16" />
      </button>
    </div>
  `,
})
export class PagerComponent {
  readonly total = input.required<number>();
  readonly size = input.required<number>();
  /** Textul pentru lista goală, ex. "Nicio persoană". */
  readonly empty = input.required<string>();
  /** Substantivul la plural, ex. "persoane". */
  readonly noun = input.required<string>();
  readonly page = model(0);
  readonly I = { ChevronLeft, ChevronRight };

  readonly count = computed(() => Math.max(1, Math.ceil(this.total() / this.size())));
  readonly current = computed(() => clamp(this.page(), this.total(), this.size()));

  readonly label = computed(() => {
    const total = this.total();
    if (!total) return this.empty();
    const from = this.current() * this.size();
    return `${from + 1}–${Math.min(total, from + this.size())} din ${total} ${this.noun()}`;
  });

  readonly items = computed(() => {
    const out: (number | '…')[] = [];
    for (let i = 0; i < this.count(); i++) {
      if (i === 0 || i === this.count() - 1 || Math.abs(i - this.current()) <= 1) {
        out.push(i);
      } else if (out[out.length - 1] !== '…') {
        out.push('…');
      }
    }
    return out;
  });
}
