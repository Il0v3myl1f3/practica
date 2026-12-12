import { Injectable, signal } from '@angular/core';

@Injectable({ providedIn: 'root' })
export class ToastService {
  readonly message = signal('');
  private timer: ReturnType<typeof setTimeout> | null = null;

  show(text: string): void {
    this.message.set(text);
    if (this.timer) {
      clearTimeout(this.timer);
    }
    this.timer = setTimeout(() => this.message.set(''), 2600);
  }

  error(err: unknown): void {
    this.show(errorText(err));
  }
}

/**
 * `detail` e textul în română pus de EntityErrorException; `message` e doar cheia
 * ("error.chatidexists"), bună de citit în log, nu de arătat omului. De aceea
 * detail are prioritate, iar cheia rămâne ultima plasă de siguranță.
 */
export function errorText(err: unknown, fallback = 'Ceva nu a mers. Încearcă din nou.'): string {
  const e = err as { status?: number; error?: { message?: string; detail?: string } };
  if (e?.status === 401) return 'Sesiunea a expirat. Autentifică-te din nou.';
  return e?.error?.detail ?? e?.error?.message ?? fallback;
}
