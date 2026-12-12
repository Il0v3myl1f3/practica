import { Component, HostListener, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../core/api.service';
import { Store } from '../core/store';
import { ToastService, errorText } from '../core/toast.service';
import { COL, EMAIL_RE, downloadCsv, findColumn, parseCsv } from '../core/csv';
import { plural } from '../core/format';
import { DiscordDirectory, DiscordMember, Recipient, RecipientUpsert, TelegramContact } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { ChannelLinkComponent } from './channel-link.component';
import { PagerComponent, pageOf } from '../shared/pager.component';
import { SelectComponent, SelectOption } from '../shared/select.component';
import {
  ChevronDown,
  Download,
  Ellipsis,
  Pencil,
  Plug,
  Plus,
  Search,
  Send,
  Trash2,
  Upload,
} from '../shared/icons';

const PAGE = 10;
const COLS = 'minmax(160px, 2fr) minmax(0, 1.4fr) 150px 110px 88px';

interface Staged extends RecipientUpsert {
  key: number;
}

/** Linie citita din fisier, cat timp celulele Telegram si Discord sunt inca text brut. */
interface Draft extends Staged {
  rawTg: string;
  rawDiscord: string;
}

const CHAT_ID_RE = /^-?\d+$/;

/** Modalul de editare serveste si lista reala, si randurile citite din fisier. */
type EditTarget = { scope: 'people'; id: number | null } | { scope: 'staged'; key: number };

@Component({
  selector: 'app-people',
  standalone: true,
  imports: [FormsModule, IconComponent, SelectComponent, PagerComponent, ChannelLinkComponent],
  template: `
    @if (staged() !== null) {
      <!-- Verificarea importului: randurile citite din fisier, editabile inainte de a fi scrise. -->
      <section class="shell">
        <div class="toolbar">
          <div class="grow">
            <b>{{ plural(staged()!.length, 'destinatar nou', 'destinatari noi') }}</b>
            <div class="notes">
              @for (n of stagedNotes(); track n) {
                <div class="note">{{ n }}</div>
              }
            </div>
          </div>
          <button type="button" class="btn btn-ghost sm" (click)="cancelImport()">Renunță</button>
          <button type="button" class="btn btn-primary sm" [disabled]="!staged()!.length" (click)="finishImport()">
            Finalizează importul
          </button>
        </div>

        <div class="tbody">
          <div class="row head" [style.gridTemplateColumns]="cols" [style.minWidth]="'740px'">
            <span>Nume</span><span>Email</span><span>Grup</span><span>Canale</span><span></span>
          </div>
          @for (s of staged(); track s.key) {
            <div class="row" [style.gridTemplateColumns]="cols" [style.minWidth]="'740px'">
              <span class="cell-strong">{{ s.firstName }} {{ s.lastName }}</span>
              <span class="cell-muted">{{ s.email }}</span>
              <span>{{ s.group }}</span>
              <span class="chans">
                @for (c of stagedChannels(s); track c) {
                  <span class="chan" [title]="c">{{ short(c) }}</span>
                }
              </span>
              <span class="cell-actions">
                <button type="button" class="icon-btn" title="Corectează linia" (click)="openEditStaged(s)">
                  <app-icon [icon]="I.Pencil" />
                </button>
                <button type="button" class="icon-btn" title="Scoate din import" (click)="dropStaged(s)">
                  <app-icon [icon]="I.Trash2" />
                </button>
              </span>
            </div>
          } @empty {
            <div class="empty">Nu a mai rămas nicio linie de importat.</div>
          }
        </div>
      </section>
    } @else {
      <section class="shell">
        <div class="toolbar people-toolbar">
          <div class="tb-row">
            <label class="search-wrap">
              <app-icon [icon]="I.Search" [size]="16" />
              <input placeholder="Caută nume, email sau grup…" [ngModel]="q()" (ngModelChange)="q.set($event); page.set(0)" />
            </label>

            <app-select
              label="Grup"
              [options]="groupOptions()"
              [value]="groupFilter()"
              (valueChange)="groupFilter.set($event); page.set(0)"
            />
          </div>

          <div class="tb-row">
            <div class="menu-wrap" data-menu>
              <button type="button" class="btn btn-ghost sm" (click)="toggleMenu('channel')">
                <app-icon [icon]="I.Plug" [size]="15" />Conectează canal<app-icon [icon]="I.ChevronDown" [size]="13" />
              </button>
              @if (openMenu() === 'channel') {
                <div class="menu">
                  <button type="button" class="menu-item" (click)="openMenu.set(null); linkChannel.set('TELEGRAM')">
                    <app-icon [icon]="I.Send" [size]="15" />Conectează Telegram
                  </button>
                  <button type="button" class="menu-item" (click)="openMenu.set(null); linkChannel.set('DISCORD')">
                    <app-icon [icon]="I.Send" [size]="15" />Conectează Discord
                  </button>
                </div>
              }
            </div>

            <div class="menu-wrap" data-menu>
              <button type="button" class="icon-btn" title="Mai multe" (click)="toggleMenu('more')">
                <app-icon [icon]="I.Ellipsis" [size]="16" />
              </button>
              @if (openMenu() === 'more') {
                <div class="menu">
                  <button type="button" class="menu-item" (click)="openMenu.set(null); file.click()">
                    <app-icon [icon]="I.Upload" [size]="15" />Importă CSV
                  </button>
                  <button type="button" class="menu-item" (click)="openMenu.set(null); exportCsv()">
                    <app-icon [icon]="I.Download" [size]="15" />Exportă CSV
                  </button>
                </div>
              }
            </div>

            @if (filtersActive()) {
              <button type="button" class="btn btn-ghost sm" (click)="resetFilters()">Curăță filtrele</button>
            }

            <span class="grow"></span>

            <button type="button" class="btn btn-primary sm" (click)="openNew()">
              <app-icon [icon]="I.Plus" [size]="15" />Adaugă contact
            </button>
          </div>

          <input #file type="file" accept=".csv,text/csv" hidden (change)="onFile($event)" />
        </div>

        <div class="tbody">
          <div class="row head" [style.gridTemplateColumns]="cols" [style.minWidth]="'740px'">
            <span>Nume</span><span>Email</span><span>Grup</span><span>Canale</span><span></span>
          </div>

          @for (p of slice(); track p.id) {
            <div class="row" [style.gridTemplateColumns]="cols" [style.minWidth]="'740px'">
              <span class="cell-strong">{{ p.name }}</span>
              <span class="cell-muted">{{ p.email }}</span>
              <span>{{ p.group }}</span>
              <span class="chans">
                @for (c of p.channels; track c) {
                  <span class="chan" [title]="c">{{ short(c) }}</span>
                }
              </span>
              <span class="cell-actions">
                <button type="button" class="icon-btn" title="Editează" (click)="openEdit(p)">
                  <app-icon [icon]="I.Pencil" />
                </button>
                <button type="button" class="icon-btn" title="Șterge" (click)="toDelete.set(p)">
                  <app-icon [icon]="I.Trash2" />
                </button>
              </span>
            </div>
          }

          @if (!filtered().length) {
            <div class="empty">Nicio persoană nu corespunde căutării.</div>
          }
        </div>

        <app-pager [total]="filtered().length" [size]="PAGE" [(page)]="page" empty="Nicio persoană" noun="persoane" />
      </section>
    }

    @if (editing()) {
      <div class="backdrop" (click)="closeEdit($event)">
        <div class="modal" (click)="$event.stopPropagation()">
          <h3>{{ editTitle() }}</h3>
          <div class="form">
            <div class="two">
              <label class="field"><span>Prenume</span><input class="input" [(ngModel)]="form.firstName" /></label>
              <label class="field"><span>Nume</span><input class="input" [(ngModel)]="form.lastName" /></label>
            </div>
            <label class="field"><span>Email</span><input class="input" type="email" [(ngModel)]="form.email" /></label>
            <label class="field">
              <span>Grup</span>
              <button type="button" class="input group-trigger" (click)="openGroupPicker()">
                <span class="group-trigger-value">{{ form.group || 'Alege un grup' }}</span>
                <app-icon [icon]="I.ChevronDown" [size]="15" />
              </button>
            </label>
            <div class="two">
              <label class="field">
                <span>Telegram chat ID</span>
                <input class="input" [(ngModel)]="form.telegramChatId" placeholder="opțional" />
              </label>
              <label class="field">
                <span>Discord user ID</span>
                <input class="input" [(ngModel)]="form.discordUserId" placeholder="opțional" />
              </label>
            </div>
            <p class="hint">Canalele fără adresă completată nu apar la selecția destinatarilor.</p>
            @if (editError()) {
              <div class="alert">{{ editError() }}</div>
            }
          </div>
          <div class="modal-actions">
            <button type="button" class="btn btn-ghost" (click)="editing.set(null)">Anulează</button>
            <button type="button" class="btn btn-primary" (click)="save()">Salvează</button>
          </div>
        </div>
      </div>
    }

    @if (groupPickerOpen()) {
      <div class="backdrop" (click)="closeGroupPicker($event)">
        <div class="modal" style="max-width:420px" (click)="$event.stopPropagation()">
          <h3>Alege un grup</h3>
          <div class="form">
            <label class="field">
              <span>Caută sau scrie un grup nou</span>
              <input
                class="input"
                [ngModel]="groupSearch()"
                (ngModelChange)="groupSearch.set($event)"
                placeholder="Marketing"
                autocomplete="off"
              />
            </label>
            <div class="group-list">
              @for (g of groupPickerOptions(); track g) {
                <button type="button" class="menu-item" [class.on]="g === form.group" (click)="pickGroup(g)">{{ g }}</button>
              }
              @if (groupSearchIsNew()) {
                <button type="button" class="menu-item" (click)="pickGroup(groupSearch().trim())">
                  <app-icon [icon]="I.Plus" [size]="14" />Creează „{{ groupSearch().trim() }}”
                </button>
              }
              @if (!groupPickerOptions().length && !groupSearchIsNew()) {
                <div class="empty">Niciun grup încă.</div>
              }
            </div>
          </div>
          <div class="modal-actions">
            <button type="button" class="btn btn-ghost" (click)="groupPickerOpen.set(false)">Închide</button>
          </div>
        </div>
      </div>
    }

    @if (linkChannel(); as ch) {
      <app-channel-link [channel]="ch" (closed)="linkChannel.set(null)" />
    }

    @if (toDelete(); as d) {
      <div class="backdrop">
        <div class="modal" style="max-width:440px">
          <h3>Ștergi acest destinatar?</h3>
          <p style="margin:0 0 4px">{{ d.name }}</p>
          <p class="modal-sub">{{ d.email }} — acțiunea nu poate fi anulată.</p>
          <div class="modal-actions">
            <button type="button" class="btn btn-ghost" (click)="toDelete.set(null)">Anulează</button>
            <button type="button" class="btn btn-danger" (click)="confirmDelete(d)">Șterge destinatarul</button>
          </div>
        </div>
      </div>
    }
  `,
  styles: [
    `
      .grow { flex: 1 1 auto; min-width: 0; }
      .people-toolbar { flex-direction: column; align-items: stretch; gap: 10px; }
      /* flex-wrap: wrap aici producea un artefact real in Chromium: cand search-wrap
         (flex-grow:1) umple exact spatiul ramas, fara slack, motorul de layout rupe
         randul pe 2 linii "invizibile" (aceeasi pozitie Y, dar inaltime dubla), lasand
         un gol sub el - reprodus si eliminat confirmat cu flex-wrap: nowrap. Randurile
         astea au mereu exact 2 elemente, nu au nevoie sa se rupa pe linii. */
      .tb-row { display: flex; align-items: center; gap: 8px 12px; flex-wrap: nowrap; }
      .menu-wrap { position: relative; }
      .menu {
        position: absolute;
        z-index: 30;
        top: calc(100% + 4px);
        left: 0;
        min-width: 210px;
        max-height: 240px;
        overflow-y: auto;
        display: flex;
        flex-direction: column;
        gap: 2px;
        padding: 8px;
        background: var(--surface);
        border-radius: var(--r-lg);
        box-shadow: var(--shadow-menu);
      }
      .menu-item {
        display: flex;
        align-items: center;
        gap: 8px;
        min-height: 36px;
        padding: 6px 10px;
        border: none;
        border-radius: var(--r-md);
        background: var(--surface);
        color: var(--ink-2);
        font-size: 13px;
        text-align: left;
        cursor: pointer;
      }
      .menu-item:hover { background: var(--line-soft); }
      .menu-item.on { background: var(--brand-soft); color: var(--brand-ink); }
      .group-trigger {
        display: flex;
        align-items: center;
        justify-content: space-between;
        gap: 8px;
        cursor: pointer;
        text-align: left;
        color: var(--ink);
      }
      .group-trigger-value { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
      .group-list {
        max-height: 260px;
        overflow-y: auto;
        display: flex;
        flex-direction: column;
        gap: 2px;
        border: 1px solid var(--line);
        border-radius: var(--r-md);
        padding: 6px;
      }
      .chans { display: flex; gap: 4px; }
      .chan {
        width: 22px;
        height: 22px;
        border-radius: 9999px;
        background: var(--brand-soft);
        color: var(--brand-ink);
        font-size: 11px;
        font-weight: 700;
        display: inline-flex;
        align-items: center;
        justify-content: center;
      }
      .form { display: flex; flex-direction: column; gap: 16px; }
      .two { display: flex; gap: 12px; flex-wrap: wrap; }
      .two > .field { flex: 1 1 160px; }
      .hint { margin: -6px 0 0; font-size: 12px; color: var(--muted); }
      .notes { margin-top: 4px; }
      .note { font-size: 13px; color: var(--warn-ink); }
    `,
  ],
})
export class PeopleComponent {
  readonly store = inject(Store);
  private api = inject(ApiService);
  private toast = inject(ToastService);

  readonly cols = COLS;
  readonly plural = plural;
  readonly I = {
    Search,
    Trash2,
    Upload,
    Download,
    Plus,
    Pencil,
    ChevronDown,
    Send,
    Plug,
    Ellipsis,
  };

  readonly q = signal('');
  readonly groupFilter = signal('');
  readonly page = signal(0);
  readonly PAGE = PAGE;
  /** Meniul deschis din bara: legarea canalelor sau import/export. */
  readonly openMenu = signal<'channel' | 'more' | null>(null);

  readonly editing = signal<EditTarget | null>(null);
  readonly editError = signal('');
  form: RecipientUpsert = blank();
  /** Modalul de alegere a grupului (nu datalist nativ - nestilizabil cross-browser). */
  readonly groupPickerOpen = signal(false);
  readonly groupSearch = signal('');

  readonly toDelete = signal<Recipient | null>(null);

  readonly staged = signal<Staged[] | null>(null);
  readonly stagedNotes = signal<string[]>([]);

  /** Dialogul de legare deschis: chat-uri Telegram sau membri Discord. */
  readonly linkChannel = signal<'TELEGRAM' | 'DISCORD' | null>(null);

  constructor() {
    this.store.loadRecipients();
    this.store.loadGroups();
  }

  filtered = computed(() => {
    const q = this.q().trim().toLowerCase();
    const g = this.groupFilter();
    return this.store
      .recipients()
      .filter(p => (!g || p.group === g) && (!q || `${p.name} ${p.email} ${p.group}`.toLowerCase().includes(q)));
  });

  slice = computed(() => pageOf(this.filtered(), this.page(), PAGE));

  filtersActive = computed(() => !!this.groupFilter() || !!this.q().trim());

  groupOptions = computed<SelectOption[]>(() => [
    { id: '', title: 'Toate grupurile', count: this.store.recipients().length },
    ...this.store.groups().map(g => ({ id: g.name, title: g.name, count: g.count })),
  ]);

  short(c: string): string {
    return { EMAIL: '@', TELEGRAM: 'TG', DISCORD: 'DC' }[c] ?? c[0];
  }

  resetFilters(): void {
    this.q.set('');
    this.groupFilter.set('');
    this.page.set(0);
  }

  toggleMenu(which: 'channel' | 'more'): void {
    this.openMenu.set(this.openMenu() === which ? null : which);
  }

  @HostListener('document:mousedown', ['$event'])
  onDocDown(e: MouseEvent): void {
    const t = e.target as HTMLElement;
    if (this.openMenu() && !t.closest?.('[data-menu]')) {
      this.openMenu.set(null);
    }
  }

  /** Grupurile care se potrivesc cu ce s-a scris in cautare; toate daca e goala. */
  groupPickerOptions = computed(() => {
    const q = this.groupSearch().trim().toLowerCase();
    const names = this.store.groupNames();
    return q ? names.filter(n => n.toLowerCase().includes(q)) : names;
  });

  /** Textul din cautare nu se potriveste cu niciun grup existent - se poate crea unul nou cu el. */
  groupSearchIsNew = computed(() => {
    const q = this.groupSearch().trim();
    return !!q && !this.store.groupNames().some(n => n.toLowerCase() === q.toLowerCase());
  });

  openGroupPicker(): void {
    this.groupSearch.set(this.form.group ?? '');
    this.groupPickerOpen.set(true);
  }

  closeGroupPicker(e: Event): void {
    if (e.target === e.currentTarget) this.groupPickerOpen.set(false);
  }

  pickGroup(name: string): void {
    if (!name) return;
    this.form.group = name;
    this.groupPickerOpen.set(false);
  }

  // ------------------------------------------------------------ editare

  editTitle = computed(() => {
    const e = this.editing();
    if (!e) return '';
    if (e.scope === 'staged') return 'Corectează linia din import';
    return e.id ? 'Editează destinatarul' : 'Destinatar nou';
  });

  openNew(): void {
    this.form = blank();
    this.form.group = this.store.groupNames()[0] ?? '';
    this.editError.set('');
    this.groupPickerOpen.set(false);
    this.editing.set({ scope: 'people', id: null });
  }

  openEditStaged(s: Staged): void {
    this.form = {
      firstName: s.firstName,
      lastName: s.lastName,
      email: s.email,
      group: s.group,
      telegramChatId: s.telegramChatId ?? '',
      discordUserId: s.discordUserId ?? '',
    };
    this.editError.set('');
    this.groupPickerOpen.set(false);
    this.editing.set({ scope: 'staged', key: s.key });
  }

  openEdit(p: Recipient): void {
    this.form = {
      firstName: p.firstName,
      lastName: p.lastName,
      email: p.email,
      group: p.group,
      telegramChatId: p.telegramChatId ?? '',
      discordUserId: p.discordUserId ?? '',
    };
    this.editError.set('');
    this.groupPickerOpen.set(false);
    this.editing.set({ scope: 'people', id: p.id });
  }

  closeEdit(e: Event): void {
    if (e.target === e.currentTarget) this.editing.set(null);
  }

  save(): void {
    const f = this.form;
    if (!f.firstName.trim() || !f.lastName.trim()) {
      return this.editError.set('Numele și prenumele sunt obligatorii.');
    }
    if (!EMAIL_RE.test(f.email.trim())) {
      return this.editError.set('Adresa de email nu este validă.');
    }
    if (!f.group.trim()) {
      return this.editError.set('Alege un grup.');
    }
    const target = this.editing();
    if (!target) return;

    if (target.scope === 'staged') {
      // Randul din import nu a fost inca scris in baza: se corecteaza local.
      // Emailul trebuie sa ramana unic si fata de lista reala, si fata de
      // celelalte randuri din acelasi fisier.
      const email = f.email.trim().toLowerCase();
      const clash =
        this.store.recipients().some(p => p.email.toLowerCase() === email) ||
        (this.staged() ?? []).some(s => s.key !== target.key && s.email.toLowerCase() === email);
      if (clash) {
        return this.editError.set('Un alt destinatar are deja acest email.');
      }
      // Aceeasi adresa Telegram/Discord la doi oameni ar duce mesajul de doua ori la unul.
      const addresses = [
        ['telegramChatId', 'Chat ID-ul'],
        ['discordUserId', 'Discord user ID-ul'],
      ] as const;
      for (const [field, label] of addresses) {
        const id = f[field]?.trim() ?? '';
        if (!id) continue;
        const taken = this.store.recipients().find(p => p[field]?.trim() === id);
        const inFile = (this.staged() ?? []).find(x => x.key !== target.key && x[field]?.trim() === id);
        const owner = taken?.name ?? (inFile ? `${inFile.firstName} ${inFile.lastName}`.trim() : '');
        if (owner) {
          return this.editError.set(`${label} ${id} e deja legat la ${owner}.`);
        }
      }
      this.staged.set((this.staged() ?? []).map(s => (s.key === target.key ? { ...s, ...f, key: s.key } : s)));
      this.editing.set(null);
      this.toast.show('Linie corectată.');
      return;
    }

    const done = () => {
      this.editing.set(null);
      this.store.loadRecipients();
      this.store.loadGroups();
      this.toast.show(target.id ? 'Destinatar actualizat.' : 'Destinatar adăugat.');
    };
    const fail = (e: unknown) => this.editError.set(errorText(e, 'Salvarea nu a reușit.'));
    if (target.id) {
      this.api.updateRecipient(target.id, f).subscribe({ next: done, error: fail });
    } else {
      this.api.createRecipient(f).subscribe({ next: done, error: fail });
    }
  }

  confirmDelete(p: Recipient): void {
    this.api.deleteRecipient(p.id).subscribe({
      next: () => {
        this.toDelete.set(null);
        this.store.loadRecipients();
        this.store.loadGroups();
        this.toast.show('Destinatar șters.');
      },
      error: e => {
        this.toDelete.set(null);
        this.toast.error(e);
      },
    });
  }

  // ---------------------------------------------------------------- CSV

  /**
   * `telegram` si `discord` sunt adresele reale ale canalelor: fara ele, un
   * export urmat de un import ar pierde tot ce nu e email. `canale` e doar
   * pentru citit in Excel — la import se ignora, fiindca se deduce din adrese.
   */
  exportCsv(): void {
    const rows = [
      ['nume', 'prenume', 'email', 'grup', 'telegram', 'discord', 'canale'],
      ...this.store
        .recipients()
        .map(p => [
          p.lastName,
          p.firstName,
          p.email,
          p.group,
          p.telegramChatId ?? '',
          p.discordUserId ?? '',
          p.channels.join(';'),
        ]),
    ];
    downloadCsv(rows, 'destinatari');
    this.toast.show(`${this.store.recipients().length} destinatari exportați în CSV.`);
  }

  onFile(e: Event): void {
    const input = e.target as HTMLInputElement;
    const f = input.files?.[0];
    input.value = '';
    if (!f) return;

    const reader = new FileReader();
    reader.onerror = () => this.toast.show('Fișierul nu a putut fi citit.');
    reader.onload = () => this.readRows(String(reader.result ?? ''));
    reader.readAsText(f, 'utf-8');
  }

  /** Canalele pe care le va primi o linie din import, deduse din adresele ei. */
  stagedChannels(s: Staged): string[] {
    const out = ['EMAIL'];
    if (s.telegramChatId?.trim()) out.push('TELEGRAM');
    if (s.discordUserId?.trim()) out.push('DISCORD');
    return out;
  }

  /** Pasul 1: citirea fisierului. Celula Telegram ramane bruta, se rezolva mai jos. */
  private readRows(text: string): void {
    const rows = parseCsv(text);
    if (rows.length < 2) return this.toast.show('Fișierul este gol sau are doar antetul.');

    const head = rows[0];
    const idx = {
      last: findColumn(head, COL.last),
      first: findColumn(head, COL.first),
      email: findColumn(head, COL.email),
      group: findColumn(head, COL.group),
      tg: findColumn(head, COL.tg),
      discord: findColumn(head, COL.discord),
    };
    const missing = (['last', 'first', 'email', 'group'] as const)
      .filter(k => idx[k] < 0)
      .map(k => ({ last: 'nume', first: 'prenume', email: 'email', group: 'grup' })[k]);
    if (missing.length) {
      return this.toast.show(`Lipsesc coloanele obligatorii: ${missing.join(', ')}.`);
    }

    const existing = new Set(this.store.recipients().map(p => p.email.toLowerCase()));
    const seen = new Set<string>();
    const added: Draft[] = [];
    const invalid: string[] = [];
    let duplicates = 0;

    rows.slice(1).forEach((r, i) => {
      // Coloanele de canale sunt optionale: lipsa lor inseamna celula goala.
      const get = (k: keyof typeof idx) => (idx[k] < 0 ? '' : (r[idx[k]] ?? '').trim());
      const last = get('last');
      const first = get('first');
      const email = get('email');
      const group = get('group');
      const line = i + 2;
      if (!last || !first || !email || !group) {
        invalid.push(`Linia ${line}: câmpuri lipsă`);
        return;
      }
      if (!EMAIL_RE.test(email)) {
        invalid.push(`Linia ${line}: email invalid (${email})`);
        return;
      }
      const key = email.toLowerCase();
      if (existing.has(key) || seen.has(key)) {
        duplicates++;
        return;
      }
      seen.add(key);
      added.push({
        key: line,
        firstName: first,
        lastName: last,
        email,
        group,
        telegramChatId: '',
        rawTg: get('tg'),
        discordUserId: '',
        rawDiscord: get('discord'),
      });
    });

    if (!added.length) {
      return this.toast.show(
        `Nicio linie validă. ${duplicates ? duplicates + ' duplicate. ' : ''}${invalid.length ? invalid.length + ' respinse.' : ''}`,
      );
    }

    const notes: string[] = [];
    if (duplicates) notes.push(`${duplicates} linii sărite — emailul există deja în listă.`);
    if (invalid.length) {
      notes.push(`${invalid.length} linii respinse: ${invalid.slice(0, 3).join('; ')}${invalid.length > 3 ? ' …' : ''}`);
    }
    this.resolveTelegram(added, notes);
  }

  /**
   * Pasul 2: celulele Telegram devin chat ID-uri. Bot API-ul nu accepta
   * `@username`, deci un username trebuie cautat in contactele botului — de
   * aici apelul HTTP. Chat ID-urile numerice nu au nevoie de el, asa ca un
   * export reimportat merge si cu botul oprit.
   */
  private resolveTelegram(drafts: Draft[], notes: string[]): void {
    const pending = drafts.filter(d => d.rawTg && !CHAT_ID_RE.test(d.rawTg));
    if (!pending.length) {
      return this.resolveDiscord(drafts, notes, []);
    }
    this.api.telegramContacts().subscribe({
      next: d => this.resolveDiscord(drafts, notes, d.contacts ?? []),
      error: () => {
        notes.push(`Telegram nu e disponibil — ${plural(pending.length, 'linie importată', 'linii importate')} fără chat.`);
        // Golim celulele nerezolvabile, ca sa nu mai fie raportate inca o data.
        pending.forEach(d => (d.rawTg = ''));
        this.resolveDiscord(drafts, notes, []);
      },
    });
  }

  /** Pasul 3: la fel ca resolveTelegram, dar cu membrii serverului Discord. */
  private resolveDiscord(drafts: Draft[], notes: string[], contacts: TelegramContact[]): void {
    const pending = drafts.filter(d => d.rawDiscord && !CHAT_ID_RE.test(d.rawDiscord));
    if (!pending.length) {
      return this.stageDrafts(drafts, notes, contacts, []);
    }
    this.api.discordMembers().subscribe({
      next: d => this.stageDrafts(drafts, notes, contacts, d.members ?? []),
      error: () => {
        notes.push(`Discord nu e disponibil — ${plural(pending.length, 'linie importată', 'linii importate')} fără Discord.`);
        pending.forEach(d => (d.rawDiscord = ''));
        this.stageDrafts(drafts, notes, contacts, []);
      },
    });
  }

  /**
   * Pasul 4: fiecare chat ID / userId ajunge la un singur destinatar. Doi
   * oameni pe acelasi chat/cont ar insemna acelasi mesaj de doua ori, deci al
   * doilea intra fara acel canal — persoana nu se pierde pentru o coloana.
   */
  private stageDrafts(drafts: Draft[], notes: string[], contacts: TelegramContact[], members: DiscordMember[]): void {
    const taken = new Map<string, string>();
    const takenDiscord = new Map<string, string>();
    for (const p of this.store.recipients()) {
      if (p.telegramChatId?.trim()) taken.set(p.telegramChatId.trim(), p.name);
      if (p.discordUserId?.trim()) takenDiscord.set(p.discordUserId.trim(), p.name);
    }

    const dropped: string[] = [];
    const staged = drafts.map(({ rawTg, rawDiscord, ...row }) => {
      const who = `${row.firstName} ${row.lastName}`.trim();

      let telegramChatId = '';
      const chatId = resolveId(rawTg, contacts.map(c => ({ ...c, id: c.chatId })));
      if (rawTg && !chatId) {
        dropped.push(`Linia ${row.key}: „${rawTg}" nu se regăsește în contactele botului`);
      } else if (chatId && taken.has(chatId)) {
        dropped.push(`Linia ${row.key}: chat ID-ul ${chatId} e deja legat la ${taken.get(chatId)} — ${who} se importă fără Telegram`);
      } else if (chatId) {
        taken.set(chatId, who);
        telegramChatId = chatId;
      }

      let discordUserId = '';
      const discordId = resolveId(rawDiscord, members.map(m => ({ ...m, id: m.userId })));
      if (rawDiscord && !discordId) {
        dropped.push(`Linia ${row.key}: „${rawDiscord}" nu se regăsește în membrii serverului`);
      } else if (discordId && takenDiscord.has(discordId)) {
        dropped.push(
          `Linia ${row.key}: contul Discord ${discordId} e deja legat la ${takenDiscord.get(discordId)} — ${who} se importă fără Discord`,
        );
      } else if (discordId) {
        takenDiscord.set(discordId, who);
        discordUserId = discordId;
      }

      return { ...row, telegramChatId, discordUserId };
    });

    if (dropped.length) {
      notes.push(`${plural(dropped.length, 'linie', 'linii')} fără un canal: ${dropped.slice(0, 3).join('; ')}${dropped.length > 3 ? ' …' : ''}`);
    }
    this.stagedNotes.set(notes);
    this.staged.set(staged);
  }

  dropStaged(s: Staged): void {
    this.staged.set((this.staged() ?? []).filter(x => x.key !== s.key));
  }

  cancelImport(): void {
    this.staged.set(null);
    this.stagedNotes.set([]);
  }

  finishImport(): void {
    const rows = this.staged() ?? [];
    this.api.importRecipients(rows.map(({ key, ...rest }) => rest)).subscribe({
      next: created => {
        this.cancelImport();
        this.store.loadRecipients();
        this.store.loadGroups();
        this.page.set(0);
        this.toast.show(`${plural(created.length, 'destinatar importat', 'destinatari importați')}.`);
      },
      error: e => this.toast.error(e),
    });
  }
}

function blank(): RecipientUpsert {
  return { firstName: '', lastName: '', email: '', group: '', telegramChatId: '', discordUserId: '' };
}

/**
 * Un ID numeric se ia ca atare; un `@username` sau un nume se caută în
 * contactele botului (Telegram) sau în membrii serverului (Discord). Un nume
 * care apare de două ori e ambiguu, deci se refuză — mai bine o linie fără
 * canal decât mesajul la altcineva.
 */
function resolveId(raw: string, known: { id: string; name: string; username: string | null }[]): string {
  const value = raw.trim();
  if (!value) return '';
  if (CHAT_ID_RE.test(value)) return value;
  const needle = value.replace(/^@/, '').toLowerCase();
  const byUsername = known.filter(k => k.username?.toLowerCase() === needle);
  const matches = byUsername.length ? byUsername : known.filter(k => k.name.trim().toLowerCase() === needle);
  return matches.length === 1 ? matches[0].id : '';
}
