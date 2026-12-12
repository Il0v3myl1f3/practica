import DOMPurify from 'dompurify';

/**
 * HTML salvat de oricine din organizatie (sau venit dintr-o arhiva de sabloane
 * importata), facut sigur de pus in DOM: fara scripturi, fara handler-e on*.
 * Pastreaza stilurile inline si chip-urile de variabile ale editorului.
 */
export function cleanHtml(html: string): string {
  return DOMPurify.sanitize(html, { ADD_ATTR: ['contenteditable', 'target'] });
}
