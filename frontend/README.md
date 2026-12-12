# Frontend

Clientul Angular al aplicației — Angular 22, SCSS, fără SSR, fără librărie de
componente (design system propriu, pe token-urile MUD).

```bash
npm install     # prima dată
npm start       # http://localhost:4200
```

Backend-ul trebuie să ruleze pe 8080. Autentificare: `admin` / `admin`.

## Structură

- `core/` — serviciul API, autentificarea JWT (interceptor + guard), store-urile
  cu semnale, parserul CSV, formatările
- `pages/` — un fișier per ecran, componente standalone cu template inline
- `shared/editor.component.ts` — editorul bogat cu chip-uri de variabile
- `styles.scss` — token-urile MUD; componentele nu hardcodează culori

Backend-ul expune deja API-ul complet la `http://localhost:8080` — vezi
`/v3/api-docs` pentru contractul OpenAPI, din care se poate genera clientul
TypeScript.

Autentificarea este pe JWT: `POST /api/authenticate` cu `{username, password}`
întoarce un token care se trimite mai departe ca `Authorization: Bearer <token>`.

Frontendul cheamă API-ul pe căi relative (`/api/...`). `npm start` le trimite
mai departe la `http://localhost:8080` prin `proxy.conf.json`, deci în dezvoltare
nu e nevoie de CORS. În producție, frontendul și `/api` trebuie servite de pe
aceeași origine (de exemplu, în spatele aceluiași reverse proxy).

HTML-ul mesajelor și al șabloanelor trece prin DOMPurify (`cleanHtml` din
`core/format.ts`) înainte să ajungă în pagină: îl poate scrie oricine din
organizație sau poate veni dintr-o arhivă importată.

## design/

Prototipul de UI și specificațiile de design:

- `Trimitere Mesaje.dc.html` — prototipul complet, se deschide direct în browser.
  Conține toate ecranele și toată logica de interacțiune.
- `MUD-DESIGN-TOKENS.md`, `MUD-TABLE-FILTERS-TOKENS.md` — token-urile sistemului
  de design MUD: culori, spațiere, tipografie, componente de tabel și filtre.
