import { Component, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Observable, catchError, map, of, switchMap } from 'rxjs';
import { ApiService } from '../core/api.service';
import { Store } from '../core/store';
import { ToastService, errorText } from '../core/toast.service';
import { IconComponent } from '../shared/icon.component';
import { Check, Pencil, RotateCcw, X } from '../shared/icons';

type LinkChannel = 'TELEGRAM' | 'DISCORD';

/** Un chat Telegram sau un membru Discord, cu destinatarul la care e legat (dacă e). */
interface Contact {
  id: string;
  name: string;
  username: string | null;
  recipientId: number | null;
  recipientName: string | null;
}

interface Directory {
  contacts: Contact[];
  server: string | null;
  link: { label: string; url: string } | null;
}

/**
 * Tot ce diferă între cele două canale. Restul (lista, legarea, schimbarea și
 * scoaterea legăturii) e același.
 */
const CHANNELS: Record<
  LinkChannel,
  {
    title: string;
    field: 'telegramChatId' | 'discordUserId';
    loading: string;
    loadFailed: string;
    empty: string;
    linked: string;
    unlinked: string;
    load: (api: ApiService) => Observable<Directory>;
    link: (api: ApiService, id: string, recipientId: number) => Observable<void>;
  }
> = {
  TELEGRAM: {
    title: 'Conectează Telegram',
    field: 'telegramChatId',
    loading: 'Se citesc contactele botului…',
    loadFailed: 'Contactele botului nu au putut fi citite.',
    empty: 'Nimeni nu i-a scris botului încă.',
    linked: 'Chat Telegram legat.',
    unlinked: 'Legătura Telegram a fost scoasă.',
    load: api =>
      api.telegramContacts().pipe(
        map(d => ({
          contacts: (d.contacts ?? []).map(c => ({ ...c, id: c.chatId })),
          server: null,
          link: d.botUsername ? { label: 'Linkul de trimis oamenilor:', url: `https://t.me/${d.botUsername}` } : null,
        })),
      ),
    link: (api, id, recipientId) => api.linkTelegram(id, recipientId),
  },
  DISCORD: {
    title: 'Conectează Discord',
    field: 'discordUserId',
    loading: 'Se citesc membrii serverului…',
    loadFailed: 'Membrii serverului nu au putut fi citiți.',
    empty: 'Niciun membru pe server încă.',
    linked: 'Cont Discord legat.',
    unlinked: 'Legătura Discord a fost scoasă.',
    load: api =>
      api.discordMembers().pipe(
        map(d => ({
          contacts: (d.members ?? []).map(m => ({ ...m, id: m.userId })),
          server: d.guildName,
          link: d.inviteUrl ? { label: 'Linkul de invitare pe server:', url: d.inviteUrl } : null,
        })),
      ),
    link: (api, id, recipientId) => api.linkDiscord(id, recipientId),
  },
};

/** Legarea chat-urilor Telegram / membrilor Discord la destinatari. */
@Component({
  selector: 'app-channel-link',
  standalone: true,
  imports: [FormsModule, IconComponent],
  template: `
    <div class="backdrop" (click)="$event.target === $event.currentTarget && closed.emit()">
      <div class="modal tg">
        <h3>{{ cfg().title }}</h3>
        @if (channel() === 'TELEGRAM') {
          <!-- Un bot nu poate scrie primul, deci chat ID-ul vine din mesajul trimis de om botului. -->
          <p class="modal-sub">
            Un bot nu poate scrie primul. Fiecare persoană deschide botul, apasă <b>Start</b>, și abia
            apoi apare aici — cu chat ID-ul ei, pe care îl legi la destinatarul potrivit.
          </p>
        } @else {
          <p class="modal-sub">
            Botul listează membrii serverului. Alege destinatarul pentru fiecare membru și apasă
            <b>Leagă</b>.
          </p>
        }

        @if (dir().server; as server) {
          <p class="tg-link">Server: <b>{{ server }}</b></p>
        }
        @if (dir().link; as l) {
          <p class="tg-link">
            {{ l.label }}
            <a [href]="l.url" target="_blank" rel="noopener">{{ l.url }}</a>
          </p>
        }

        @if (error()) {
          <div class="alert">{{ error() }}</div>
        }

        @if (loading()) {
          <div class="empty">{{ cfg().loading }}</div>
        } @else if (!error()) {
          <div class="tg-list">
            @for (c of dir().contacts; track c.id) {
              <div class="tg-row">
                <span class="tg-who">
                  <span class="cell-strong">{{ c.name }}</span>
                  <span class="cell-muted">{{ c.username ? '@' + c.username + ' · ' : '' }}{{ c.id }}</span>
                </span>
                @if (c.recipientId && editing() !== c.id) {
                  <span class="tg-done"><app-icon [icon]="I.Check" [size]="14" />{{ c.recipientName }}</span>
                  <button type="button" class="icon-btn" title="Schimbă destinatarul" (click)="startRelink(c)">
                    <app-icon [icon]="I.Pencil" [size]="14" />
                  </button>
                  <button type="button" class="icon-btn" title="Dezleagă" (click)="unlink(c)">
                    <app-icon [icon]="I.X" [size]="14" />
                  </button>
                } @else {
                  <select class="input" [ngModel]="pick()[c.id] ?? ''" (ngModelChange)="choose(c.id, $event)">
                    <option value="">Alege destinatarul…</option>
                    @for (p of store.recipients(); track p.id) {
                      <option [value]="p.id">{{ p.name }} — {{ p.email }}</option>
                    }
                  </select>
                  <button
                    type="button"
                    class="btn btn-primary sm"
                    [disabled]="!pick()[c.id] || busy() === c.id"
                    (click)="link(c)"
                  >
                    Leagă
                  </button>
                  @if (c.recipientId) {
                    <button type="button" class="btn btn-ghost sm" (click)="editing.set(null)">Anulează</button>
                  }
                }
              </div>
            } @empty {
              <div class="empty">{{ cfg().empty }}</div>
            }
          </div>
        }

        <p class="hint">
          @if (channel() === 'TELEGRAM') {
            Telegram ține mesajele neconfirmate circa 24 de ore. Dacă o persoană nu mai apare în listă,
            roagă-o să scrie din nou botului.
          } @else {
            Botul poate trimite mesaje private doar cuiva care e pe același server cu el și nu a
            dezactivat DM-urile de la membrii serverului.
          }
        </p>

        <div class="modal-actions">
          <button type="button" class="btn btn-ghost" (click)="load()">
            <app-icon [icon]="I.RotateCcw" [size]="15" />Reîncarcă
          </button>
          <span class="grow"></span>
          <button type="button" class="btn btn-ghost" (click)="closed.emit()">Închide</button>
        </div>
      </div>
    </div>
  `,
  styles: [
    `
      .grow { flex: 1 1 auto; }
      .hint { margin: -6px 0 0; font-size: 12px; color: var(--muted); }
      .modal.tg { max-width: 620px; display: flex; flex-direction: column; gap: 12px; }
      .tg-link { margin: 0; font-size: 13px; }
      .tg-link a { color: var(--brand-ink); }
      .tg-list { max-height: 46vh; overflow-y: auto; display: flex; flex-direction: column; }
      .tg-row {
        display: flex;
        align-items: center;
        gap: 10px;
        padding: 10px 2px;
        border-bottom: 1px solid var(--line);
      }
      .tg-row:last-child { border-bottom: 0; }
      .tg-who { flex: 1 1 auto; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
      .tg-who > span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
      .tg-row select { flex: 0 1 230px; min-width: 0; }
      .tg-done {
        display: inline-flex;
        align-items: center;
        gap: 6px;
        font-size: 13px;
        font-weight: 600;
        color: var(--ok-ink);
      }
    `,
  ],
})
export class ChannelLinkComponent {
  readonly store = inject(Store);
  private api = inject(ApiService);
  private toast = inject(ToastService);

  readonly channel = input.required<LinkChannel>();
  readonly closed = output<void>();
  readonly I = { Check, Pencil, RotateCcw, X };

  readonly cfg = computed(() => CHANNELS[this.channel()]);
  readonly dir = signal<Directory>({ contacts: [], server: null, link: null });
  readonly loading = signal(false);
  readonly error = signal('');
  /** id contact -> id-ul destinatarului ales în select, cât timp nu s-a apăsat Leagă. */
  readonly pick = signal<Record<string, string>>({});
  /** Contactul la care rulează o cerere, ca butonul lui să nu poată fi apăsat de două ori. */
  readonly busy = signal<string | null>(null);
  /** Contactul aflat în modul "schimbă destinatarul": selectul revine în locul bifei verzi. */
  readonly editing = signal<string | null>(null);

  ngOnInit(): void {
    this.load();
  }

  load(): void {
    this.loading.set(true);
    this.error.set('');
    this.cfg()
      .load(this.api)
      .subscribe({
        next: d => {
          this.dir.set(d);
          this.loading.set(false);
        },
        error: e => {
          this.dir.set({ contacts: [], server: null, link: null });
          this.error.set(errorText(e, this.cfg().loadFailed));
          this.loading.set(false);
        },
      });
  }

  choose(id: string, recipientId: string): void {
    this.pick.set({ ...this.pick(), [id]: recipientId });
  }

  startRelink(c: Contact): void {
    this.choose(c.id, c.recipientId ? String(c.recipientId) : '');
    this.editing.set(c.id);
  }

  /**
   * link() din backend refuză o adresă deja legată, deci la schimbarea
   * destinatarului scoatem întâi vechea legătură, apoi legăm noul destinatar.
   */
  link(c: Contact): void {
    const recipientId = Number(this.pick()[c.id]);
    if (!recipientId) return;
    this.busy.set(c.id);
    const link$ = this.cfg().link(this.api, c.id, recipientId);
    const work$ =
      c.recipientId && c.recipientId !== recipientId
        ? this.clearAddress(c.recipientId).pipe(
            catchError(() => of(null)),
            switchMap(() => link$),
          )
        : link$;
    work$.subscribe({
      next: () => this.done(this.cfg().linked),
      error: e => this.fail(e, 'Legarea nu a reușit.'),
    });
  }

  unlink(c: Contact): void {
    if (!c.recipientId) return;
    this.busy.set(c.id);
    this.clearAddress(c.recipientId).subscribe({
      next: () => this.done(this.cfg().unlinked),
      error: e => this.fail(e, 'Dezlegarea nu a reușit.'),
    });
  }

  private done(message: string): void {
    this.busy.set(null);
    this.editing.set(null);
    this.store.loadRecipients();
    // Reîncărcăm lista, ca rândul să apară imediat cu noua legătură.
    this.load();
    this.toast.show(message);
  }

  private fail(e: unknown, fallback: string): void {
    this.busy.set(null);
    this.error.set(errorText(e, fallback));
  }

  /**
   * Golește adresa acestui canal la un destinatar existent. updateRecipient
   * rescrie toate canalele din payload, deci pornim de la destinatarul curent.
   */
  private clearAddress(recipientId: number): Observable<unknown> {
    const r = this.store.recipients().find(p => p.id === recipientId);
    if (!r) return of(null);
    return this.api.updateRecipient(recipientId, {
      firstName: r.firstName,
      lastName: r.lastName,
      email: r.email,
      group: r.group,
      telegramChatId: r.telegramChatId ?? '',
      discordUserId: r.discordUserId ?? '',
      [this.cfg().field]: '',
    });
  }
}
