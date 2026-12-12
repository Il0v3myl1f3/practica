import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  ComposePayload,
  DiscordDirectory,
  Group,
  GroupUpsert,
  MessageDetail,
  MessageView,
  Overview,
  Recipient,
  RecipientUpsert,
  SendPayload,
  SendResult,
  TelegramDirectory,
  Template,
} from './models';

/** Un apel per lucru de care are nevoie un ecran. Totul e deja scopat pe organizație. */
@Injectable({ providedIn: 'root' })
export class ApiService {
  private http = inject(HttpClient);

  overview(): Observable<Overview> {
    return this.http.get<Overview>(`/api/app/overview`);
  }

  recipients(): Observable<Recipient[]> {
    return this.http.get<Recipient[]>(`/api/app/recipients`);
  }

  createRecipient(body: RecipientUpsert): Observable<Recipient> {
    return this.http.post<Recipient>(`/api/app/recipients`, body);
  }

  updateRecipient(id: number, body: RecipientUpsert): Observable<Recipient> {
    return this.http.put<Recipient>(`/api/app/recipients/${id}`, body);
  }

  deleteRecipient(id: number): Observable<void> {
    return this.http.delete<void>(`/api/app/recipients/${id}`);
  }

  importRecipients(rows: RecipientUpsert[]): Observable<Recipient[]> {
    return this.http.post<Recipient[]>(`/api/app/recipients/bulk`, rows);
  }

  groups(): Observable<Group[]> {
    return this.http.get<Group[]>(`/api/app/groups`);
  }

  createGroup(body: GroupUpsert): Observable<Group> {
    return this.http.post<Group>(`/api/app/groups`, body);
  }

  updateGroup(id: number, body: GroupUpsert): Observable<Group> {
    return this.http.put<Group>(`/api/app/groups/${id}`, body);
  }

  deleteGroup(id: number): Observable<void> {
    return this.http.delete<void>(`/api/app/groups/${id}`);
  }

  /** Contactele botului de Telegram. 409 dacă Telegramul real nu e pornit. */
  telegramContacts(): Observable<TelegramDirectory> {
    return this.http.get<TelegramDirectory>(`/api/app/telegram/contacts`);
  }

  linkTelegram(chatId: string, recipientId: number): Observable<void> {
    return this.http.post<void>(`/api/app/telegram/link`, { chatId, recipientId });
  }

  /** Membrii serverului Discord. 409 dacă Discordul real nu e pornit. */
  discordMembers(): Observable<DiscordDirectory> {
    return this.http.get<DiscordDirectory>(`/api/app/discord/members`);
  }

  linkDiscord(userId: string, recipientId: number): Observable<void> {
    return this.http.post<void>(`/api/app/discord/link`, { userId, recipientId });
  }

  templates(): Observable<Template[]> {
    return this.http.get<Template[]>(`/api/app/templates`);
  }

  createTemplate(body: Template): Observable<Template> {
    return this.http.post<Template>(`/api/app/templates`, body);
  }

  updateTemplate(id: number, body: Template): Observable<Template> {
    return this.http.put<Template>(`/api/app/templates/${id}`, body);
  }

  /** Toate sabloanele, ca arhiva ZIP cu cate un HTML fiecare. */
  exportTemplatesZip(): Observable<Blob> {
    return this.http.get(`/api/app/templates/export`, { responseType: 'blob' });
  }

  importTemplatesZip(file: File): Observable<Template[]> {
    const form = new FormData();
    form.append('file', file);
    return this.http.post<Template[]>(`/api/app/templates/import`, form);
  }

  deleteTemplate(id: number): Observable<void> {
    return this.http.delete<void>(`/api/app/templates/${id}`);
  }

  sent(): Observable<MessageView[]> {
    return this.http.get<MessageView[]>(`/api/app/messages`);
  }

  message(id: number): Observable<MessageDetail> {
    return this.http.get<MessageDetail>(`/api/app/messages/${id}`);
  }

  send(body: SendPayload): Observable<SendResult> {
    return this.http.post<SendResult>(`/api/app/messages/send`, body);
  }

  /** Starea unei trimiteri puse la coadă. Suficient de ieftin pentru poll la câteva secunde. */
  sendStatus(id: number): Observable<SendResult> {
    return this.http.get<SendResult>(`/api/app/messages/${id}/status`);
  }

  drafts(): Observable<MessageView[]> {
    return this.http.get<MessageView[]>(`/api/app/drafts`);
  }

  saveDraft(body: ComposePayload): Observable<MessageView> {
    return this.http.post<MessageView>(`/api/app/drafts`, body);
  }

  /** Înlocuiește ciorna întreagă; răspunsul are un id nou. */
  updateDraft(id: number, body: ComposePayload): Observable<MessageView> {
    return this.http.put<MessageView>(`/api/app/drafts/${id}`, body);
  }

  deleteDraft(id: number): Observable<void> {
    return this.http.delete<void>(`/api/app/drafts/${id}`);
  }
}
