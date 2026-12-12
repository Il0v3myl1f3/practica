# Curățarea backendului — plan de implementare

> **Pentru agenți:** SUB-SKILL OBLIGATORIU: superpowers:executing-plans (ales: execuție nativă). Pașii folosesc checkbox-uri (`- [ ]`).

**Scop:** închidem gaura de securitate dintre organizații, reparăm bug-urile de corectitudine, scoatem interogările N+1 și numărătorile făcute în Java și împărțim `AppService`/`AppResource` pe ecrane. Măsurăm înainte și după: latență, interogări SQL per request și linii de cod.

**Arhitectură:** frontendul apelează doar `/api/authenticate` și `/api/app/**`. Stratul CRUD generat de JHipster se șterge în bloc. `/api/app/**` își păstrează căile și forma JSON. Se schimbă doar implementarea din spate, plus erorile: toate devin ProblemDetail cu `detail` în română, câmpul pe care frontendul îl citește deja.

**Tech stack:** Spring Boot (JHipster 9.1.0), Hibernate 6, PostgreSQL 18, Liquibase, Jakarta Bean Validation, Maven wrapper.

**Spec:** cererile din conversație: punctele 1–4 din analiza inițială (5, testele, scos explicit), DTO-uri ca record-uri, benchmark-uri și linii de cod înainte și după.

## Constrângeri globale

- **Nu se scriu teste noi.** Se repară doar aserția greșită din testul existent (Task 1, pasul 4).
- Căile `/api/app/**`, metodele HTTP și câmpurile JSON ale răspunsurilor de succes rămân identice. Frontendul nu se modifică.
- Mesajele de eroare sunt în română, fără diacritice în cod Java (convenția existentă din `errors/`).
- Erorile de business folosesc factory-urile `*Exception` din `errors/` (pattern-ul existent). Codul din `service/app` nu mai aruncă `IllegalArgumentException`.
- `backend/.env` nu intră în niciun commit.
- Commit-urile se termină cu `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Comenzile se rulează din `backend/`, dacă nu e scris altfel.
- După fiecare task: `./mvnw -q -DskipTests compile` și `./mvnw -q test` trec.

## Ce trebuie verificat la review

1. **Parolele în log:** `PasswordChangeDTO` ca record și-ar scrie parolele în `toString()`, iar `LoggingAspect` loghează argumentele controllerelor. Acoperit în Task 2, pasul 2.
2. **Organizația unui utilizator nou:** primul request al unui user fără organizație e o citire (`GET /overview`). Organizația trebuie să se creeze și să rămână salvată, chiar dacă tranzacția apelantului e `readOnly`. Acoperit în Task 4. Verificare la benchmark: userul `user` nu are organizație într-o bază nouă? Vezi pasul 4 din Task 4.
3. **Import cu rânduri invalide:** un rând prea lung sau gol se sare, nu strică tot importul. Acoperit în Task 7, pasul 3.
4. **Două request-uri simultane cu același email** nu trebuie să creeze doi destinatari, iar al doilea primește 400 cu mesajul în română, nu 500. Acoperit în Task 5.
5. **Lista de mesaje trimise nu mai încarcă imaginile din baza de date** doar ca să le numere. Acoperit în Task 6, se vede la benchmark (`GET /messages`).

---

### Task 0: Măsurători de referință (înainte de orice schimbare)

**Fișiere:**
- Creează: `docs/benchmark/bench.sh`, `docs/benchmark/loc.sh` (în rădăcina repo-ului)
- Creează (generate): `docs/benchmark/inainte.csv`, `docs/benchmark/inainte-loc.md`

**Interfețe:**
- Produce: `bench.sh <eticheta>` → `docs/benchmark/<eticheta>.csv` cu coloanele `scenariu,ms_median,ms_p95,sql_per_request`; `loc.sh <eticheta>` → `docs/benchmark/<eticheta>-loc.md`. Task 9 le rulează din nou cu `dupa`.

- [ ] **Pasul 1: `loc.sh`** numără pentru `backend/src/main/java`: fișiere, linii totale, linii nevide, pe total și pe fiecare pachet de prim nivel (`config`, `domain`, `errors`, `repository`, `security`, `service`, `web`, rest). Ieșirea e un tabel markdown.

- [ ] **Pasul 2: `bench.sh`**, complet automat și identic pentru „înainte” și „după”:
  1. `./mvnw -q -DskipTests package`, apoi pornește `java -jar target/*.jar` cu `--spring.datasource.url=jdbc:postgresql://localhost:5499/bench`, `--application.messaging.dispatcher.poll-interval=1h` (dispecerul nu rulează, deci nu face SQL în fundal) și `--application.messaging.channels.{email,telegram,discord}.provider=mock` (nimic real nu pleacă, oricare ar fi variabilele de mediu). Logurile sunt pe `WARN`, ca `LoggingAspect` să nu influențeze timpii.
  2. Înainte de pornire: container nou `docker run --rm -d --name notificari-bench -p 127.0.0.1:5499:5432 -e POSTGRES_USER=notificariMud -e POSTGRES_DB=bench -e POSTGRES_HOST_AUTH_METHOD=trust postgres:18 -c shared_preload_libraries=pg_stat_statements`, apoi `create extension pg_stat_statements`. Baza de dev a utilizatorului nu se atinge.
  3. Login `admin/admin` (date seed JHipster).
  4. Seed măsurat: 10 grupuri; import `POST /recipients/bulk` de 1000 de destinatari (50% cu `telegramChatId`, 25% cu `discordUserId`), cu timpul total înregistrat ca scenariul `import_1000`; 20 de trimiteri `POST /messages/send` către toți cei 1000, pe EMAIL+TELEGRAM, fiecare cu o imagine PNG de ~50 KB, cu mediana înregistrată ca `send_1000`; 5 ciorne.
  5. Pentru fiecare endpoint: 10 request-uri de încălzire, apoi 30 măsurate (`curl -w %{time_total}`). Scenariile sunt `GET /overview`, `/recipients`, `/groups`, `/templates`, `/messages`, `/drafts`, `/messages/{id}`, `/messages/{id}/status`. `sql_per_request` = (suma `calls` din `pg_stat_statements` după − înainte) / 30.
  6. Oprește procesul java pornit de script (după PID) și containerul.

- [ ] **Pasul 3: Rulează pe codul actual (HEAD `92b9c8a`)**

Rulează: `bash ../docs/benchmark/loc.sh inainte && bash ../docs/benchmark/bench.sh inainte`
Rezultat așteptat: `inainte.csv` cu 10 rânduri de scenarii și `inainte-loc.md`.

- [ ] **Pasul 4: Commit** (`docs/benchmark/*`): `chore: add benchmark and loc scripts with baseline`

---

### Task 1: Ștergerea API-ului generat pentru entități

**Fișiere de șters** (sub `backend/src/main/java/md/mud/notificari/`), 54 în total:

- `web/rest/`: `{Membership,MessageAttachment,MessageChannel,MessageRecipient,Message,MessageTemplate,Organization,RecipientChannel,RecipientGroup,Recipient}Resource`
- `service/`: `{Membership,MessageAttachment,MessageChannel,MessageRecipient,Message,MessageTemplate,Organization,RecipientChannel,RecipientGroup,Recipient}Service`, `MessageQueryService`, `RecipientQueryService`
- `service/criteria/`, tot folderul (3 fișiere)
- `service/dto/`: `{Membership,MessageAttachment,MessageChannel,MessageRecipient,Message,MessageTemplate,Organization,RecipientChannel,RecipientGroup,Recipient}DTO`
- `service/mapper/`: `EntityMapper` + cele 10 `*Mapper` pentru entitățile de mai sus
- `repository/`: `{MessageRecipient,Message,RecipientChannel,RecipientGroup,Recipient}Repository`
- `errors/`: `MembershipException`, `OrganizationException`, `RecipientGroupException`

**De modificat:**
- `repository/{Membership,MessageAttachment,MessageChannel,MessageTemplate}Repository.java` → doar `extends JpaRepository<X, Long> {}`
- `src/test/java/.../service/app/TemplateArchiveServiceTest.java:86,89`
- `backend/README.md` (secțiunile „API” și „Modelul de date”), `README.md` din rădăcină (blocul de regenerare)

- [ ] **Pasul 1:** șterge fișierele cu `git rm` (lista de mai sus).
- [ ] **Pasul 2:** golește cele 4 repository-uri păstrate. Apelanții metodelor `find*WithEagerRelationships`, `find*WithToOneRelationships` și `findByUserIsCurrentUser` erau doar serviciile șterse.
- [ ] **Pasul 3:** verifică cu `grep -rnE "service\.criteria|EntityMapper|(Recipient|Message|Membership|Organization)[A-Za-z]*(DTO|Mapper|Service|QueryService|Resource)\b|(Membership|Organization|RecipientGroup)Exception" src/main/java src/test/java`. Rezultat așteptat: nicio linie.
- [ ] **Pasul 4:** în `TemplateArchiveServiceTest.arhivaFaraHtmlSauFisierStricatSuntRespinse`, `isInstanceOf(IllegalArgumentException.class)` devine `isInstanceOf(MessageTemplateException.class)`, de 2 ori. Serviciul aruncă deja `MessageTemplateException.invalidArchive()`/`emptyArchive()`, deci testul pica și înainte de schimbări.
- [ ] **Pasul 5:** în README, scoate lista de endpoint-uri generate și filtrarea pe criterii. „Modelul de date” spune acum că `app.jdl` nu se mai regenerează: o schimbare de model înseamnă changelog Liquibase + editarea entității din `domain/`, ca la `added_archived_at_to_Recipient`. README-ul din rădăcină trimite la secțiunea aceasta.
- [ ] **Pasul 6:** `./mvnw -q -DskipTests compile && ./mvnw -q test` → `BUILD SUCCESS`.
- [ ] **Pasul 7: Commit** `refactor: remove generated JHipster entity CRUD layer`

---

### Task 2: `UserDTO` și `PasswordChangeDTO` ca record-uri

**Fișiere:** `service/dto/UserDTO.java`, `service/dto/PasswordChangeDTO.java`, `service/mapper/UserMapper.java` (liniile 92–149), `web/rest/AccountResource.java:130-133`

**Interfețe:**
- Produce: `public record UserDTO(Long id, String login) implements Serializable`, cu constructorul `public UserDTO(User user)`; `public record PasswordChangeDTO(String currentPassword, String newPassword) implements Serializable`.

- [ ] **Pasul 1:** `UserDTO` devine record cu constructorul secundar `this(user.getId(), user.getLogin())`.
- [ ] **Pasul 2:** `PasswordChangeDTO` devine record și suprascrie `toString()` → `"PasswordChangeDTO{currentPassword=***, newPassword=***}"`.
- [ ] **Pasul 3:** în `AccountResource`, `getNewPassword()`/`getCurrentPassword()` devin `newPassword()`/`currentPassword()`.
- [ ] **Pasul 4:** șterge `toDtoId`, `toDtoIdSet`, `toDtoLogin`, `toDtoLoginSet` din `UserMapper` (nu au apelanți) și importurile rămase fără folos.
- [ ] **Pasul 5:** compilează și testează → `BUILD SUCCESS`.
- [ ] **Pasul 6: Commit** `refactor: turn UserDTO and PasswordChangeDTO into records`

---

### Task 3: Împărțirea `AppService` și `AppResource` pe ecrane (doar mutare de cod)

Comportamentul rămâne identic. Doar se mută codul și se elimină duplicatele.

**Fișiere:**
- Creează: `service/app/RecipientAppService.java`, `service/app/TemplateAppService.java`, `service/app/MessageAppService.java`
- Creează: `web/rest/RecipientAppResource.java`, `web/rest/TemplateAppResource.java`, `web/rest/MessageAppResource.java` (toate `@RequestMapping("/api/app")`)
- Șterge: `service/app/AppService.java`, `web/rest/AppResource.java`
- Modifică: `service/app/SendCoordinator.java`, `service/app/TelegramLinkService.java`, `service/app/DiscordLinkService.java`, `docs/notificari.md` (în `backend/`; referințele la `AppService`/`AppResource`)

**Interfețe (produse, folosite de Task 4–7):**
- `RecipientAppService`: `recipients()`, `createRecipient(RecipientUpsert)`, `updateRecipient(Long, RecipientUpsert)`, `deleteRecipient(Long)`, `importRecipients(List<RecipientUpsert>)`, `groups()`, `createGroup(GroupUpsert)`, `updateGroup(Long, GroupUpsert)`, `deleteGroup(Long)`, plus noile:
  - `public void linkAddress(Channel channel, String address, Long recipientId)`: căutarea proprietarului + upsert-ul rândului `RecipientChannel` cu `verified=true`, mutate din `TelegramLinkService.link` și `DiscordLinkService.link`;
  - `public Map<String, RecipientChannel> linkedAddresses(Channel channel)`: înlocuiește cele două `linkedByAddress` identice;
  - `public static String fullName(Recipient r)`: o singură variantă, cu fallback pe email dacă numele e gol (varianta din link services), folosită peste tot.
- `TemplateAppService`: `templates()`, `createTemplate(TemplateView)`, `updateTemplate(Long, TemplateView)`, `deleteTemplate(Long)`, `importTemplates(List<TemplateView>)`.
- `MessageAppService`: `overview()`, `sentMessages()`, `drafts()`, `message(Long)`, `saveDraft(ComposePayload)`, `deleteDraft(Long)`, `send(SendPayload)`, `sendStatus(Long)`.
- Controllerele: `RecipientAppResource` = recipients, groups, telegram, discord; `TemplateAppResource` = templates (inclusiv export/import); `MessageAppResource` = overview, messages, drafts. Fiecare metodă își păstrează exact calea și semnătura din `AppResource`.

- [ ] **Pasul 1:** mută metodele în cele 3 servicii, cu helperii privați lângă singurul lor apelant. `MessageAppService` primește `RecipientAppService` pentru `groups()` în `overview()`.
- [ ] **Pasul 2:** `TelegramLinkService.link` și `DiscordLinkService.link` păstrează doar validarea specifică (chat ID gol, provider activ, format id Discord) și apelează `linkAddress`. `directory()` folosește `linkedAddresses`.
- [ ] **Pasul 3:** împarte controllerele. Handler-ul `@ExceptionHandler(IllegalArgumentException.class)` merge temporar în fiecare controller care îl folosea (dispare în Task 7).
- [ ] **Pasul 4:** verifică cu `grep -rn "AppService\b\|AppResource\b" src/main/java docs` → nicio linie, cu excepția numelor noi.
- [ ] **Pasul 5:** compilează și testează → `BUILD SUCCESS`.
- [ ] **Pasul 6: Commit** `refactor: split AppService and AppResource by screen`

---

### Task 4: `TenantService` — organizația unui user nou și o singură interogare pe request

**Fișiere:**
- Modifică: `service/app/TenantService.java`, `repository/app/AppMembershipRepository.java`
- Creează: `src/main/resources/config/liquibase/changelog/messaging/20261212100000_added_unique_constraints.xml` (folderul `messaging` e inclus ultimul, deci toate tabelele există deja)

**Interfețe:**
- Produce: `public Long currentOrganizationId()`; `public Organization currentOrganization()` (referință `getReferenceById`, fără query); `public User currentUser()` (neschimbat).
- `AppMembershipRepository`: `@Query("select m.organization.id from Membership m where m.user.login = :login order by m.id asc limit 1") Optional<Long> findOrganizationIdByLogin(@Param("login") String login)` înlocuiește `findFirstForUser`.

- [ ] **Pasul 1:** `currentOrganizationId()` memorează rezultatul în `RequestContextHolder` (atributul `TenantService.orgId`, scope request). Fără request activ nu memorează. Clasa nu mai are `@Transactional`.
- [ ] **Pasul 2:** dacă nu există membership, organizația se creează într-un `TransactionTemplate` cu `PROPAGATION_REQUIRES_NEW`. Astfel commit-ul are loc chiar dacă apelantul e într-o tranzacție `readOnly` (bug-ul de acum). Dacă commit-ul aruncă `DataIntegrityViolationException` (alt request a creat-o între timp), se recitește membership-ul.
- [ ] **Pasul 3:** changeset-ul `20261212100000-1` (toate bazele): `addUniqueConstraint tableName="membership" columnNames="user_id" constraintName="ux_membership__user_id"`.
- [ ] **Pasul 4:** toți apelanții `tenant.currentOrganization().getId()` și `orgId()` trec pe `currentOrganizationId()`. Verificare la smoke test: `user/user` pe o bază nouă, primul request `GET /api/app/overview` → 200, iar al doilea request vede aceeași organizație (`GET /groups` întoarce aceleași id-uri).
- [ ] **Pasul 5:** compilează și testează → `BUILD SUCCESS`.
- [ ] **Pasul 6: Commit** `fix: create tenant organization outside read-only transactions`

---

### Task 5: Unicitate în baza de date și erori clare

**Fișiere:**
- Modifică: changelog-ul din Task 4 (adaugă changeset-ul `-2`), `errors/ExceptionTranslator.java`, `errors/MessageException.java`, `service/app/MessageAppService.java` (`parseChannels`)

- [ ] **Pasul 1:** changeset-ul `20261212100000-2`, cu `dbms="postgresql"` (H2 nu are indecși parțiali sau pe expresii):

```sql
create unique index ux_recipient__org_email on recipient (organization_id, lower(email)) where archived_at is null;
create unique index ux_recipient_group__org_name on recipient_group (organization_id, lower(name));
create unique index ux_message_template__org_name on message_template (organization_id, lower(name));
```

Adresele Telegram/Discord rămân verificate doar în Java: unicitatea ar trece prin `recipient.organization_id`, deci prin alt tabel. Se marchează în cod cu `// ponytail:`, cu limita (o cursă rară între două legări simultane) și upgrade-ul posibil (o coloană `organization_id` pe `recipient_channel`).

- [ ] **Pasul 2:** în `ExceptionTranslator.handleAnyException`, o `DataIntegrityViolationException` al cărei `getMostSpecificCause().getMessage()` conține numele unui index se înlocuiește înainte de procesare: `ux_recipient__org_email` → `RecipientException.emailAlreadyUsed()`, `ux_recipient_group__org_name` → `GroupException.nameAlreadyUsed()`, `ux_message_template__org_name` → `MessageTemplateException.nameAlreadyUsed()`. Orice altă excepție merge pe calea de acum.
- [ ] **Pasul 3:** `MessageException.invalidChannel(String raw)` → 400, `"Canal necunoscut: " + raw + "."`, cheia `invalidchannel`. `parseChannels` o aruncă în loc să lase `Channel.valueOf` să arunce `IllegalArgumentException` cu numele clasei Java.
- [ ] **Pasul 4:** compilează și testează → `BUILD SUCCESS`. Smoke: `POST /messages/send` cu `"channels":["FAX"]` → 400 cu `detail` „Canal necunoscut: FAX.”
- [ ] **Pasul 5: Commit** `fix: enforce uniqueness in the database and reject unknown channels clearly`

---

### Task 6: Performanță — numărători în SQL, fără N+1

**Fișiere:** `repository/app/AppRecipientRepository.java`, `AppRecipientChannelRepository.java`, `AppMessageRepository.java`, `AppMessageRecipientRepository.java`, `repository/MessageAttachmentRepository.java`, `service/app/RecipientAppService.java`, `MessageAppService.java`, `service/messaging/dispatch/MessageStatusRecalculator.java`

**Interfețe (repository-uri):**
- `AppRecipientRepository`:
  - `@Query("select r.recipientGroup.id, count(r) from Recipient r where r.organization.id = :orgId and r.archivedAt is null group by r.recipientGroup.id") List<Object[]> countActiveByGroup(@Param("orgId") Long orgId)`;
  - `@Query("select distinct r from Recipient r left join fetch r.channelses where r.organization.id = :orgId and r.archivedAt is null and r.id in :ids") List<Recipient> findSendTargets(@Param("orgId") Long orgId, @Param("ids") List<Long> ids)` înlocuiește `findByOrganizationIdAndArchivedAtIsNullAndIdIn`.
- `AppRecipientChannelRepository`: `@Query("select c.recipient from RecipientChannel c where c.recipient.organization.id = :orgId and c.recipient.archivedAt is null and c.channel = :channel and c.address = :address and c.recipient.id <> :exceptId order by c.id limit 1") Optional<Recipient> findAddressOwner(...)`. `exceptId = -1L` înseamnă „oricine”.
- `AppMessageRepository`: `@Query("select coalesce(avg(coalesce(m.recipientCount, 0)), 0) from Message m where m.organization.id = :orgId and m.status <> :draft") double averageRecipientCount(...)`; `@Query("select a.message.id, count(a) from MessageAttachment a where a.message.organization.id = :orgId group by a.message.id") List<Object[]> attachmentCounts(@Param("orgId") Long orgId)`.
- `AppMessageRecipientRepository`: `@Query("select mr.status, count(mr) from MessageRecipient mr where mr.message.id = :messageId group by mr.status") List<Object[]> countByStatus(...)` înlocuiește `statusesForMessage`. Are și metoda `default Map<DeliveryStatus, Long> statusCounts(Long messageId)`, folosită de `sendStatus` și de `MessageStatusRecalculator`.
- `MessageAttachmentRepository`: `long countByMessageId(Long messageId)`.

- [ ] **Pasul 1:** `groups()` folosește `countActiveByGroup`, nu mai încarcă toți destinatarii.
- [ ] **Pasul 2:** `overview()` folosește `countByOrganizationIdAndStatusNot`, `averageRecipientCount` (rotunjit cu `Math.round`), `countByOrganizationIdAndStatus(SENT)` și `countByOrganizationIdAndStatus(DRAFT)`. Nu mai încarcă mesajele.
- [ ] **Pasul 3:** `addressOwner`/`linkAddress`/`freeAddress` folosesc `findAddressOwner`, nu mai încarcă toate adresele organizației pentru fiecare rând de import.
- [ ] **Pasul 4:** `send()` folosește `findSendTargets` (canalele vin în același query) și salvează livrările cu un singur `saveAll(list)`.
- [ ] **Pasul 5:** `sentMessages()`/`drafts()` iau numărul de imagini din `attachmentCounts`, iar `message(id)` din `countByMessageId`. `toView(Message)` primește numărul ca parametru și nu mai atinge `getAttachmentses()`, care încărca fișierele.
- [ ] **Pasul 6:** `sendStatus()` și `MessageStatusRecalculator` folosesc `statusCounts`.
- [ ] **Pasul 7:** compilează și testează → `BUILD SUCCESS`.
- [ ] **Pasul 8: Commit** `perf: aggregate in SQL and drop N+1 queries in app services`

---

### Task 7: Bean Validation și limite pentru atașamente

**Fișiere:** `service/app/AppDtos.java`, cele 3 `*AppResource`, `RecipientAppService.java`, `TemplateAppService.java`, `MessageAppService.java`, `errors/ExceptionTranslator.java`, `errors/MessageException.java`, `errors/MessageTemplateException.java`, `docs/notificari.md` (secțiunea despre forma erorilor, liniile ~420–430)

**Constrângeri pe record-uri** (mesajele exact așa):

| Record.câmp | Constrângeri | Mesaj |
|---|---|---|
| `RecipientUpsert.firstName` | `@NotBlank`, `@Size(max=60)` | „Prenumele este obligatoriu.” / „Prenumele are cel mult 60 de caractere.” |
| `RecipientUpsert.lastName` | `@NotBlank`, `@Size(max=60)` | „Numele este obligatoriu.” / „Numele are cel mult 60 de caractere.” |
| `RecipientUpsert.email` | `@NotBlank`, `@Size(max=254)`, `@Pattern("^\\s*[^\\s@]+@[^\\s@]+\\.[^\\s@]+\\s*$")` | „Emailul este obligatoriu.” / „Emailul are cel mult 254 de caractere.” / „Emailul nu este valid.” |
| `RecipientUpsert.group` | `@NotBlank`, `@Size(max=80)` | „Grupul este obligatoriu.” / „Numele grupului are cel mult 80 de caractere.” |
| `RecipientUpsert.telegramChatId`, `.discordUserId` | `@Size(max=254)` | „Adresa are cel mult 254 de caractere.” |
| `GroupUpsert.name` | `@NotBlank`, `@Size(max=80)` | „Numele grupului este obligatoriu.” / „Numele grupului are cel mult 80 de caractere.” |
| `TemplateView.name` | `@NotBlank`, `@Size(max=120)` | „Numele sablonului este obligatoriu.” / „Numele sablonului are cel mult 120 de caractere.” |
| `TemplateView.description` | `@Size(max=500)` | „Descrierea are cel mult 500 de caractere.” |
| `TemplateView.subject`, `ComposePayload.subject` | `@Size(max=200)` | „Subiectul are cel mult 200 de caractere.” |
| `ComposePayload.attachments` | `@Size(max=10)`, elemente `@Valid` | „Poti atasa cel mult 10 imagini.” |
| `AttachmentPayload.fileName` | `@NotBlank`, `@Size(max=255)` | „Imaginea nu are nume.” / „Numele imaginii are cel mult 255 de caractere.” |
| `AttachmentPayload.contentType` | `@Pattern("image/.+")` | „Se pot atasa doar imagini.” |
| `AttachmentPayload.dataBase64` | `@NotBlank`, `@Size(max=7_000_000)` (~5 MB decodat) | „Imaginea e goala.” / „O imagine poate avea cel mult 5 MB.” |
| `SendPayload.message` | `@NotNull`, `@Valid` | „Mesajul lipseste.” |

- [ ] **Pasul 1:** adaugă constrângerile. Pune `@Valid` pe `@RequestBody` la create/update recipient, create/update group, create/update template, `saveDraft` și `send`. Nu îl pune pe cele două importuri.
- [ ] **Pasul 2:** în `ExceptionTranslator.getCustomizedErrorDetails`, pentru `MethodArgumentNotValidException` cu `getFieldError() != null`, întoarce `getFieldError().getDefaultMessage()`, înaintea ramurii de producție. Frontendul afișează `detail`.
- [ ] **Pasul 3:** `importRecipients` și `importTemplates` validează fiecare rând cu `jakarta.validation.Validator` (injectat) și sar rândurile cu încălcări (`LOG.debug`). `required(...)` dispare. Câmpurile se fac `trim()` la scriere, ca acum.
- [ ] **Pasul 4:** în `persistMessage`, suma lungimilor decodate ale imaginilor > 20 MB → `MessageException.attachmentsTooLarge()` (400, „Imaginile depasesc impreuna 20 MB.”, cheia `attachmentstoolarge`). Limita de 20 MB e sub cei 25 MB acceptați de Gmail.
- [ ] **Pasul 5:** `TemplateAppResource.importTemplates`: „Nu ai ales niciun fisier.” devine `MessageTemplateException.noFile()`, iar `IOException` devine `MessageTemplateException.invalidArchive()`. Handler-ele `IllegalArgumentException` din controllere se șterg. Verifică cu `grep -rn "IllegalArgumentException" src/main/java/md/mud/notificari/service/app src/main/java/md/mud/notificari/web/rest/*AppResource.java` → nicio linie.
- [ ] **Pasul 6:** în `docs/notificari.md`, paragraful despre a doua formă de eroare (`{ "message": "<text>" }`, `AppResource.java:181`) se rescrie: toate erorile sunt acum ProblemDetail, cu textul în `detail`.
- [ ] **Pasul 7:** compilează și testează → `BUILD SUCCESS`. Smoke: `POST /recipients` cu `firstName` de 61 de caractere → 400, `detail` = „Prenumele are cel mult 60 de caractere.”; import cu un rând fără email → rândul e sărit, restul intră.
- [ ] **Pasul 8: Commit** `feat: validate app payloads with Bean Validation and cap attachments`

---

### Task 8: Smoke test complet

- [ ] **Pasul 1:** pornește aplicația cu `bench.sh` oprit, pe containerul de benchmark. Rulează pașii smoke din Task 4, 5 și 7, plus: `/api/recipients` și `/api/messages` → 404; `GET /api/users` → `[{"id":…,"login":…}]`; `POST /api/account/change-password` → 200, iar logul nu conține parola.
- [ ] **Pasul 2:** dacă vreun pas pică, se repară în task-ul care deține codul, cu commit separat `fix: …`.

---

### Task 9: Măsurători după și raport

**Fișiere:** creează `docs/benchmark/dupa.csv`, `docs/benchmark/dupa-loc.md`, `docs/benchmark/rezultate.md`

- [ ] **Pasul 1:** `bash ../docs/benchmark/loc.sh dupa && bash ../docs/benchmark/bench.sh dupa`.
- [ ] **Pasul 2:** `rezultate.md` conține: tabelul înainte/după pe scenarii (ms median, p95, SQL/request, diferența în %), tabelul de linii de cod pe pachete, mediul (CPU, JDK, PostgreSQL 18 în Docker, 1000 destinatari / 20 mesaje × 2000 livrări) și o frază de interpretare pentru fiecare scenariu cu diferență > 20%.
- [ ] **Pasul 3: Commit** `docs: benchmark and line counts before/after cleanup`
