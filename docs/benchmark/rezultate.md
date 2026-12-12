# Benchmark și linii de cod: înainte și după curățarea backendului

**Înainte:** `92b9c8a` (master). **După:** branch-ul `refactor/backend-cleanup`, cu 8 commit-uri.
Scripturile sunt [`bench.sh`](bench.sh) + [`bench.py`](bench.py) și [`loc.sh`](loc.sh); datele brute sunt în
[`inainte.csv`](inainte.csv) / [`dupa.csv`](dupa.csv) și [`inainte-loc.md`](inainte-loc.md) / [`dupa-loc.md`](dupa-loc.md).

## Mediul de test

- AMD Ryzen 7 8845HS, 30 GB RAM, Windows 11, JDK 25.0.2
- PostgreSQL 18 în Docker Desktop (container nou la fiecare rulare, `pg_stat_statements` activ)
- Aplicația pornită din jar, profil `dev`, loguri pe `WARN`, canale pe `mock`, dispecerul oprit
- Datele: 1000 de destinatari în 10 grupuri (50% cu Telegram, 25% cu Discord), 20 de trimiteri
  către toți pe EMAIL + TELEGRAM (2000 de livrări fiecare, cu o imagine de 50 KB), 5 ciorne
- GET-uri: 10 request-uri de încălzire, apoi 30 măsurate. `send_1000`: 20 măsurate. `import_1000`: o singură rulare.
- „SQL/request” = câte interogări a executat PostgreSQL per request (din `pg_stat_statements`).

## Latență și interogări

| Scenariu | ms înainte | ms după | Δ timp | SQL înainte | SQL după | Δ SQL |
|---|---:|---:|---:|---:|---:|---:|
| import 1000 de destinatari | 41 042 | 17 439 | **−58%** | 14 316 | 9 317 | −35% |
| trimitere către 1000 | 1 166 | 214 | **−82%** | 3 050 | 2 047 | −33% |
| GET overview | 160,5 | 13,0 | **−92%** | 10 | 9 | −10% |
| GET recipients | 23,7 | 20,9 | −12% | 3 | 2 | −33% |
| GET groups | 22,5 | 7,5 | **−67%** | 4 | 3 | −25% |
| GET templates | 30,2 | 29,7 | −2% | 3 | 2 | −33% |
| GET messages | 129,1 | 122,1 | −5% | 3 | 3 | 0% |
| GET drafts | 38,6 | 37,4 | −3% | 3 | 3 | 0% |
| GET message detail | 33,6 | 30,1 | −10% | 4 | 4 | 0% |
| GET message status | 17,6 | 15,1 | −14% | 4 | 3 | −25% |

Valorile sunt mediane; p95 e în fișierele CSV. Diferențele sub ~15% la GET-urile mici sunt
în zgomotul unei mașini de dezvoltare.

**Ce explică diferențele mari:**

- **overview (−92%)**: înainte încărca toate mesajele trimise, cu canalele lor, și toți cei
  1000 de destinatari doar ca să-i numere pe grupuri. Acum sunt 9 interogări `count`/`avg`.
- **trimiterea (−82%)**: canalele fiecărui destinatar se încărcau separat (N+1, ~1000 de
  interogări). Acum vin în același query cu destinatarii. Cele ~2000 de interogări rămase sunt
  INSERT-urile livrărilor, câte una pe (destinatar, canal).
- **importul (−58%)**: pentru fiecare rând, verificarea „adresa e deja legată?” încărca toate
  adresele Telegram/Discord ale organizației, așa că importul creștea pătratic. Acum e un query țintit.
  Contribuie și id-ul organizației, calculat o dată pe request, nu de 4–5 ori.
- **groups (−67%)**: aceeași numărătoare pe grupuri, făcută acum în SQL.
- **o interogare mai puțin la aproape orice request**: organizația se află dintr-un singur
  query după login, nu prin user + membership.

**Ce nu s-a îmbunătățit și de ce:** `GET messages` rămâne la ~122 ms. Numărul de imagini se
calculează acum în SQL, dar și înainte imaginile veneau din cache-ul de nivel 2 (Ehcache), nu
din baza de date, deci numărul de interogări e același. Ipoteza, neverificată: timpul se duce pe
citirea câmpurilor `@Lob` (`body_html`), pe care PostgreSQL le servește printr-un protocol
separat, nevăzut de `pg_stat_statements`. Același tipar apare la `GET templates` (4 rânduri cu
`@Lob body`, 30 ms) față de `GET recipients` (1000 de rânduri fără `@Lob`, 21 ms). Următorul
pas ar fi maparea `bodyHtml`/`body` ca `text` (`@JdbcTypeCode(SqlTypes.LONGVARCHAR)`) în loc de `@Lob`.

## Linii de cod (`backend/src/main/java`)

| Pachet | Fișiere înainte | Fișiere după | Linii înainte | Linii după | Δ linii |
|---|---:|---:|---:|---:|---:|
| config | 18 | 18 | 1 061 | 1 061 | 0 |
| domain | 19 | 19 | 2 310 | 2 310 | 0 |
| errors | 14 | 11 | 656 | 655 | −1 |
| repository | 20 | 15 | 702 | 402 | −300 |
| security | 6 | 6 | 275 | 275 | 0 |
| service | 82 | 49 | 8 757 | 5 241 | −3 516 |
| web | 21 | 13 | 2 890 | 1 068 | −1 822 |
| restul | 8 | 8 | 306 | 306 | 0 |
| **total** | **188** | **139** | **16 957** | **11 318** | **−5 639 (−33%)** |

Pe tot branch-ul (`git diff --shortstat` pe `backend/src/main`): 87 de fișiere atinse,
+1 377 / −6 984 de linii. Aproape toată scăderea vine din CRUD-ul generat pe entități, care
nu era folosit. Codul nou (cele 3 servicii și 3 controllere pe ecrane, validarea,
interogările agregate) e doar ușor mai lung decât vechiul `AppService` + `AppResource`.

## Frontend

Măsurat cu `bash docs/benchmark/front.sh <eticheta>` (linii din `frontend/src`, bundle din `ng build` de producție). Detalii: [inainte-front.md](inainte-front.md), [dupa-front.md](dupa-front.md).

| | Înainte | După |
|---|---:|---:|
| Linii (total `frontend/src`) | 6.317 | 6.187 |
| `people.component.ts` | 1.382 | 864 |
| Bundle inițial | 298,2 kB | 296,4 kB |
| Toate fișierele JS + CSS | 494,1 kB | 521,4 kB |

Totalul de linii scade puțin: dialogul comun Telegram/Discord (`channel-link.component.ts`) și paginarea (`pager.component.ts`) sunt fișiere noi. Bundle-ul total crește cu ~27 kB din cauza DOMPurify, care se încarcă doar cu editorul și cu detaliul mesajului trimis (`core/html.ts`), nu la pornire.
