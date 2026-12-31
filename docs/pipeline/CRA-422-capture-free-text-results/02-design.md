# Design: CRA-422 — Capture free-text results from a hearing (backend: load and save the draft)

> **Stage 2 — Architecture & Design** · Service: `service-cp-crime-hearing-results-unstructured-drafts`
> **Jira: [CRA-422](https://hmcts.atlassian.net/browse/CRA-422)** (CPR-02) · Programme: CRA-216
> Branch: `docs/CRA-422-DOCS` · Input: [`00-input-brief.md`](00-input-brief.md) ·
> Requirements: [`01-requirements.md`](01-requirements.md) ·
> ADRs: [`../adrs/CRA-422-capture-free-text-results.md`](../adrs/CRA-422-capture-free-text-results.md)
> Sources: LLD "CRA-CPR Tool Replacement – Low-Level Design" (export of 23 Dec 2026, cited as §n),
> contract `api-cp-crime-hearing-results-unstructured-drafts` **0.0.3** (generated `SubmissionApi`,
> models in `…openapi.model`), `V1001__submission_and_submission_email.sql`, CDKS
> (`cp-case-document-knowledge-service`, read-only pattern reference).
> Status: **draft, awaiting review in the docs PR.** All thirteen ADRs were agreed with the requester
> on 2026-12-23, one by one, and are marked *Accepted* pending team review in the docs PR. No code,
> configuration or migration changes in this PR.

---

## 0. Summary

Implement `SubmissionApi.getSubmission` and `SubmissionApi.saveDraft` in the existing MbD service.
Both operations make **one `hearing.get.hearing` call as the user** (about 5 s, no retry), check the
stored or sent tree against it (LLD §4.2), and build the full `SubmissionState`. Save also checks
the reason for use against reference data (as the system user, about 2 s), and writes the draft
row in **one short transaction** guarded by `If-Match` → `row_version`, which is a JPA `@Version`
(Hibernate's `UPDATE … WHERE id = ? AND row_version = ?`), and the partial unique index
`ux_sub_one_draft_per_hearing_day` for the concurrent first save. Save is one synchronous flow
(hearing call, checks, write, response); no task manager (ADR-010). **No Flyway migration is
needed.** No
cp-task-manager, no Service Bus, no new Drools rule, no new route.

### Open questions resolved here

| OQ | Blocking? | Decision (short) | ADR |
|----|-----------|------------------|-----|
| OQ-001 announced time | yes | Raw string kept in `content.announcedTime` (what load returns); `announced_time` (TIME) written only when the value is a valid `HH:mm`, otherwise `NULL`. Save never fails on the time | ADR-001 |
| OQ-002 `hasUnsubmittedChanges` | yes | `true` whenever a `DRAFT` row exists, `false` otherwise | ADR-002 |
| OQ-004 `rules` | no | Computed as designed from state + "day sits" + Magistrates' + tree not empty + send window; `canSubmit` is `true` for a submittable draft even while submit answers 501 | ADR-002 |
| OQ-003 reasons dataset (TC-8) | yes | Build against the proposed §5.1 shape behind `ReferenceDataClient`; temporary switch `CP_UD_REASONS_VALIDATION_ENABLED`, default `false`; set `true` in Flux once TC-8 is live. **Deferred:** CRA-500 is a placeholder (`ReasonForUseService`, `REASON_REQUIRED` only) until the reasons requirements are agreed | ADR-003 |
| OQ-013 `reason_for_use_text` on save | no | Save writes it: from today's list when valid; kept as stored when the retired-but-saved exemption applies; `NULL` while the switch is off | ADR-003 |
| OQ-014 which "today" | no | Europe/London calendar date at the time of the request | ADR-003 |
| OQ-020 reference data timeout | no | Read 2 s, connect 1 s, configurable | ADR-003 |
| OQ-005 hearing day not found on load | yes | Hearing found, day not sitting → `200`, stored tree filtered, all `rules` false. Hearing not found (empty answer or `404`) → load `502 DEPENDENCY_FAILED`, save `422 HEARING_DAY_NOT_FOUND`; no contract change | ADR-004 |
| OQ-009 hearing response shapes | no | Path, media type, failure mapping and `sittingDay` → Europe/London date fixed here; to be confirmed on SIT | ADR-004 |
| OQ-008 `court_centre_id` / `court_room_id` | yes | From the sitting day's `hearingDays[]` entry, else `hearing.courtCentre`; refreshed on every save. No court centre or room → save refused, `502 DEPENDENCY_FAILED` + metric; columns stay `NOT NULL` (no `V1002`); LLD to be updated later | ADR-005 |
| OQ-010, OQ-011, OQ-012, OQ-022 hearing check | OQ-012 yes | Cloned offences checked by ID; selected defendant left with no offences is unselected; case left with no selected defendant is removed; an empty tree is accepted and stored; the service never adds items; names and URNs not stored, added from hearing on every response | ADR-006 |
| OQ-007 Magistrates' check | no | `hearing.jurisdictionType == "MAGISTRATES"` | ADR-007 |
| OQ-016, OQ-017 If-Match and order of checks | no | Strong quoted or bare digits only; anything else never matches (409); blank = missing (428). Order: binding → structure (400) → hearing (403/502/503) → If-Match (409) → all 422 rules together → write (409 on race) | ADR-008 |
| OQ-015 counting characters | no | `String.length()` (UTF-16 code units), as the browser counts | ADR-009 |
| — persistence and locking | — | JPA `@Version` on `row_version`, status checked on the managed entity, first save persisted (not merged) with version 1; HTTP calls before the one write transaction; no task manager | ADR-010 |
| — outbound HTTP | — | Apache HttpClient 5 as CDKS (`RestClientFactoryConfig`), automatic retries off; one `cqrsRestClient` for the gateway, built with the static `RestClient.builder()` as CDKS | ADR-011 |
| — request strictness | — | Check what the client sends, drop what it sends extra, never fill in what it leaves out: unknown properties ignored (Spring default), IDs not in the hearing removed, a subset saved as sent; client DTOs ignore unknown fields; missing `cases`/`applications` treated as empty (OQ-026) | ADR-012, ADR-006 |
| OQ-006, OQ-018, OQ-019 | no | Discard stays 501; emergency switch arrives with submit; first save after submit copies `submission_id`, `based_on_id`, the reason exemption and the version's reason wording only | ADR-013 |

Not resolved here (not design questions): OQ-023 (missing AC4, PO) and OQ-024 (sources, requester).
New questions raised by this design: OQ-025, OQ-026 (§21).

---

## 1. Pattern & rationale

**Bucket: new capability inside an existing MbD service** (rubric row "new REST API over existing
data, lightweight service"). The service, its schema (`V1001`), the contract (0.0.3), the routes and
the rules already exist; this ticket fills two stub methods. Nothing here is event-sourced and no
other context's data is read from a database: hearing and reference data are read over their CQRS
query APIs at request time (the hearing response is also the user's access filter, §4.2, §4.9).

- **Data ownership:** the service owns `submission` and `submission_email`. Hearing owns cases,
  defendants, offences and applications; reference data owns the reasons for use. Nothing from
  hearing is copied into the database except the IDs in the tree, the court centre and room, and
  offence/application number, title and wording **as the UI sent them** (FR-026).
- **No events.** The only cross-context integration in this ticket is synchronous reads. Events
  (Service Bus, outbox) arrive with submit (§4.3, §4.4, §6).
- **Rejected:** a separate "draft check" service; caching hearing in the service (§8: no caching);
  a JPQL bulk update for locking and an asynchronous save through the task manager (ADR-010);
  storing names and URNs in the draft (ADR-006).

---

## 2. Overview and components

```mermaid
flowchart LR
    UI["cpp-ui-hearing<br/>Send to admin tab"] -->|"GET .../submission<br/>PUT .../submission/draft<br/>CJSCPPUID, If-Match"| GW["IDAM gateway"]
    GW --> F1

    subgraph UDS["service-cp-crime-hearing-results-unstructured-drafts"]
        F1["ActionHeaderFilter<br/>(CPP-ACTION)"] --> F2["cp-auth-rules-filter<br/>(Drools, usersgroups)"]
        F2 --> F3["cp-audit-filter<br/>(off unless CP_UD_AUDIT_ENABLED)"]
        F3 --> C["SubmissionController<br/>implements SubmissionApi"]
        C --> S["SubmissionService<br/>(no transaction)"]
        S --> V["DraftStructureValidator<br/>DraftRulesValidator"]
        S --> HC["HearingCheckService<br/>(pure filter)"]
        S --> R["ReasonForUseService"]
        S --> A["SubmissionStateMapper<br/>(MapStruct)"]
        S --> Q["SubmissionQueryService<br/>(read-only tx)"]
        S --> W["SubmissionWriter<br/>(one write tx)"]
        Q --> REPO["SubmissionRepository<br/>SubmissionEmailRepository"]
        W --> REPO
        S --> HCL["HearingClient"]
        R --> RDC["ReferenceDataClient"]
        C -.errors.-> GEH["GlobalExceptionHandler<br/>problem+json"]
    end

    F2 -->|"permissions (user)"| UG["usersgroups"]
    HCL -->|"hearing.get.hearing<br/>as the user, 5 s, no retry"| HQ["hearing-query-api"]
    RDC -->|"unstructured-draft-reasons?date<br/>as the system user, 2 s"| RD["referencedata-query-api"]
    REPO --> DB[("Postgres 17<br/>schema unstructured_drafts")]
```

Request pipeline for both operations (details in §8 and §9):

1. Filters (unchanged): `ActionHeaderFilter` (415/406, sets `CPP-ACTION`), rules filter (401/403),
   audit filter.
2. Argument binding by the generated `SubmissionApi`: path, headers, body (400; missing `If-Match`
   → 428).
3. `SubmissionService` orchestrates; it opens **no** transaction itself. HTTP calls happen with no
   database connection held (`open-in-view: false`, Hikari `auto-commit: false`).
4. Reads go through `SubmissionQueryService` (`@Transactional(readOnly = true)`), writes through
   `SubmissionWriter` (`@Transactional`), separate beans so the proxies apply (no self-invocation).

---

## 3. Sequence diagrams

### 3.1 Load, nothing saved (`NOT_STARTED`) — FR-001, FR-002, FR-020; AC-001, AC-002, AC-048

```mermaid
sequenceDiagram
    autonumber
    participant UI as Hearing UI
    participant F as Filters
    participant C as SubmissionController
    participant S as SubmissionService
    participant H as HearingClient
    participant Q as SubmissionQueryService
    participant DB as Postgres
    UI->>F: GET /hearings/H/D/submission, CJSCPPUID U
    F->>F: action get-submission, rule admits U
    F->>C: getSubmission(U, H, D)
    C->>S: load(H, D, U)
    S->>H: getHearing(H, as U)
    H-->>S: HearingSnapshot (Magistrates, D sitting)
    S->>Q: currentState(H, D)
    Q->>DB: SELECT draft row, latest SUBMITTED row
    DB-->>Q: none
    Q-->>S: DayState.notStarted
    S->>S: assemble: NOT_STARTED, empty draft, rules true/false/false
    S-->>C: SubmissionState, draftVersion 0
    C-->>UI: 200, ETag "0"
```

### 3.2 First save of a day — FR-010, FR-013, FR-015, FR-020 to FR-036; AC-010, AC-015, AC-016

```mermaid
sequenceDiagram
    autonumber
    participant UI as Hearing UI
    participant C as SubmissionController
    participant S as SubmissionService
    participant V as Validators
    participant H as HearingClient
    participant Q as SubmissionQueryService
    participant R as ReasonForUseService
    participant RD as ReferenceDataClient
    participant W as SubmissionWriter
    participant DB as Postgres
    UI->>C: PUT .../submission/draft, If-Match "0", DraftContent
    C->>S: save(H, D, U, ifMatch, body)
    S->>V: structure rules on the tree as sent
    V-->>S: ok (else 400 INVALID_REQUEST)
    S->>H: getHearing(H, as U)
    H-->>S: HearingSnapshot
    S->>Q: currentState(H, D)
    Q-->>S: NOT_STARTED, current version 0
    S->>S: If-Match 0 equals 0
    S->>V: rules: day sits, Magistrates, text length, reason present
    S->>R: check reason (no exemption on a first save)
    R->>RD: GET unstructured-draft-reasons?date=today, as system user
    RD-->>R: valid reasons
    R-->>S: valid, wording
    S->>S: all 422 errors together, else continue
    S->>S: HearingCheckService filters tree, logs removals by ID
    S->>S: court centre and room from the sitting day
    S->>W: insertDraft(new id, new submissionId, rowVersion 1, ...)
    W->>DB: INSERT submission (one transaction)
    DB-->>W: ok
    W-->>S: Submission row
    S-->>C: SubmissionState DRAFT, draftVersion 1
    C-->>UI: 200, ETag "1"
```

### 3.3 Later save — FR-012, FR-015; AC-018, AC-040

```mermaid
sequenceDiagram
    autonumber
    participant UI as Hearing UI
    participant S as SubmissionService
    participant H as HearingClient
    participant Q as SubmissionQueryService
    participant R as ReasonForUseService
    participant W as SubmissionWriter
    participant DB as Postgres
    UI->>S: PUT draft, If-Match "3", tree
    S->>S: structure rules
    S->>H: getHearing(H, as U)
    H-->>S: HearingSnapshot
    S->>Q: currentState(H, D)
    Q-->>S: DRAFT row, row_version 3, reason VOLUME_IN_COURTROOM
    S->>S: If-Match 3 equals 3
    S->>R: check reason, exemption VOLUME_IN_COURTROOM
    R-->>S: same code as saved, accepted without a call
    S->>S: filter tree, court centre and room
    S->>W: save(H, D, expected 3, ...)
    W->>DB: SELECT draft row (managed entity, status DRAFT)
    W->>W: rowVersion 3 equals 3; apply new values
    W->>DB: flush: UPDATE submission SET ..., row_version = 4 WHERE id AND row_version 3
    DB-->>W: 1 row (0 rows would be ObjectOptimisticLockingFailureException, 409)
    W-->>S: row_version 4
    S-->>UI: 200, ETag "4", full state
```

### 3.4 Stale If-Match — FR-012; AC-012, AC-013

```mermaid
sequenceDiagram
    autonumber
    participant UI as Hearing UI
    participant S as SubmissionService
    participant H as HearingClient
    participant Q as SubmissionQueryService
    UI->>S: PUT draft, If-Match "3"
    S->>S: structure rules
    S->>H: getHearing(H, as U)
    H-->>S: HearingSnapshot (user may see the hearing)
    S->>Q: currentState(H, D)
    Q-->>S: DRAFT row_version 4, updated_by U2, updated_at T2
    S->>S: 3 is not 4
    S-->>UI: 409 DRAFT_CHANGED, updatedBy U2, updatedAt T2
    Note over S: no reference data call, no write
```

The hearing call comes **before** the If-Match comparison so that a `409` (which names a user ID
and a time) is only ever returned to a user hearing admits (NFR-004; ADR-008).

### 3.5 Concurrent first save — FR-014; AC-017

```mermaid
sequenceDiagram
    autonumber
    participant A as User A request
    participant B as User B request
    participant W as SubmissionWriter
    participant DB as Postgres
    participant Q as SubmissionQueryService
    Note over A,B: both read NOT_STARTED and pass every check with If-Match "0"
    A->>W: insertDraft(H, D)
    W->>DB: INSERT (tx A)
    B->>W: insertDraft(H, D)
    W->>DB: INSERT (tx B) waits on the unique index
    DB-->>W: tx A commits
    W-->>A: row_version 1
    A-->>A: 200, ETag "1"
    DB-->>W: tx B fails on ux_sub_one_draft_per_hearing_day
    W-->>B: DataIntegrityViolationException (tx B rolled back)
    B->>Q: currentState(H, D) in a new read
    Q-->>B: DRAFT row of A, updated_by A, updated_at TA
    B-->>B: 409 DRAFT_CHANGED, updatedBy A, updatedAt TA
```

The same mapping applies to two concurrent later saves: the second `UPDATE` matches no row (the
first has moved `row_version` on) and the request gets `409` with the winner's details (AC-014).

### 3.6 Load after save (round trip) — FR-003, FR-007, FR-025; AC-003, AC-007, AC-019, AC-031

```mermaid
sequenceDiagram
    autonumber
    participant UI as Hearing UI
    participant S as SubmissionService
    participant H as HearingClient
    participant Q as SubmissionQueryService
    participant HC as HearingCheckService
    participant M as Mappers
    UI->>S: GET .../submission
    S->>H: getHearing(H, as U)
    H-->>S: HearingSnapshot
    S->>Q: currentState(H, D)
    Q-->>S: DRAFT row (content, reason, priority, row_version 4)
    S->>HC: filter stored content against the snapshot (no write)
    HC-->>S: filtered tree + removals logged
    S->>M: content to Draft, URNs and names from the snapshot
    S-->>UI: 200, ETag "4", same draft as the save returned, if hearing has not changed
```

---

## 4. Package and class layout

Base package `uk.gov.hmcts.cp.unstructureddrafts`. Names follow CDKS (`controllers`,
`services`, `services/mapper`, `repo`, `domain`, `clients/<system>`, `clients/common`,
`clients/config`, `http`, `config`, `util`), except that the exceptions live in a top-level
`exception` package, not CDKS's `controllers/exception`, because services throw them too (PR #15
review). **New** unless marked *changed*.

| Package / class | Responsibility | FR |
|---|---|---|
| `controllers/SubmissionController` *(changed)* | Overrides `getSubmission(UUID cjscppuid, UUID hearingId, LocalDate hearingDay, String correlationId)` and `saveDraft(UUID cjscppuid, String ifMatch, UUID hearingId, LocalDate hearingDay, DraftContent body, String correlationId)` (signatures as generated in 0.0.3). Thin: delegates to `SubmissionService`, returns `ResponseEntity.ok().eTag(EntityTags.format(v)).body(state)`. `discardDraftChanges` stays not overridden (501) | FR-001, FR-010 |
| `controllers/GlobalExceptionHandler` | `@RestControllerAdvice`; one `@ExceptionHandler` per exception type (§12); builds contract `CodedProblem`, `Problem`, `ConflictProblem`, `RulesProblem` with `Content-Type: application/problem+json`; catch-all → 500 | FR-011, FR-038, FR-034 |
| `exception/InvalidDraftException` | Structure rule broken (400) | FR-029 |
| `exception/PreconditionRequiredException` | Blank `If-Match` (428) | FR-011 |
| `exception/DraftChangedException` | 409; carries `updatedBy`, `updatedAt` when known | FR-012, FR-014 |
| `exception/RulesFailedException` | 422; carries `List<RuleError>` | FR-030 to FR-034 |
| `exception/DependencyAccessDeniedException` | Hearing refused the user (403) | FR-027 |
| `exception/DependencyFailedException` | 502; carries `Dependency` | FR-027, FR-033 |
| `exception/DependencyUnavailableException` | 503; `Dependency.HEARING` → `HEARING_UNAVAILABLE`, `REFERENCE_DATA` → `DEPENDENCY_UNAVAILABLE` | FR-027, FR-033 |
| `exception/Dependency` | Enum `HEARING`, `REFERENCE_DATA` | — |
| `services/SubmissionService` | Orchestrates load and save in the order of §8; no `@Transactional` | FR-001 to FR-036 |
| `services/SubmissionQueryService` | `@Transactional(readOnly = true)` `currentState(hearingId, day)` → `DayState` (draft row, latest SUBMITTED row, its `submission_email` row, `basedOnVersion`) | FR-002 to FR-005 |
| `services/SubmissionWriter` | `@Transactional` `save(…, expectedRowVersion)`: for a first save, `EntityManager.persist` of a new draft with `rowVersion` 1, then flush; otherwise load the managed draft (status `DRAFT`), compare `rowVersion` with `If-Match`, apply values, flush (`@Version` check). Returns the new `row_version` or throws `DraftChangedException` | FR-013 to FR-017 |
| `services/DayState` | Record: `Optional<Submission> draft`, `Optional<Submission> latestSubmitted`, `Optional<SubmissionEmail> latestEmail`, `Integer basedOnVersion`; derives `status()` and `currentVersion()` | FR-002 to FR-004, FR-012 |
| `services/HearingCheckService` | The one hearing check helper (CRA-498): two steps, called in this order by `SubmissionService`: `hearing(hearingId, userId)` calls `HearingClient` as the user and returns `Optional<HearingSnapshot>` (empty when hearing does not know the hearing), before any database read; `check(snapshot, hearingDay, SubmissionContent, Operation)` applies the LLD §4.2 algorithm (§9) with no call and no write, and returns `Result(checked content, removals by kind)`. Nested `Operation` (`LOAD`, `SAVE`) and `Kind` enums | FR-020 to FR-024 |
| `services/DraftStructureValidator` | The `if`/`then`/`contains` rules the generated code does not enforce (400) | FR-029 |
| `services/DraftRulesValidator` | Collects 422 `RuleError`s: `HEARING_DAY_NOT_FOUND`, `NOT_MAGISTRATES_HEARING`, `TEXT_TOO_LONG` (with field paths), `REASON_REQUIRED` | FR-013, FR-030, FR-031, FR-034 |
| `services/ReasonForUseService` | Exemption, switch, reference data call, `REASON_INVALID`, wording for `reason_for_use_text` | FR-032, FR-033 |
| `services/mapper/SubmissionStateMapper` *(CRA-499)* | One MapStruct mapper (`componentModel = "spring"`, as CDKS `QueryMapper`): builds `SubmissionState` (§10): status, draft block, `latestVersion`, `rules`, `submissionId`; the stored tree → `ResultCase`/`ResultApplication` with `caseUrn` and `name` from the snapshot. Field-for-field mappings (offences, applications, enums) are generated; the rest are default methods. Replaces the planned `SubmissionStateAssembler`, `DraftMapper` and `VersionSummaryMapper` | FR-002 to FR-008, FR-025 |
| `services/AnnouncedTimes` | `Optional<LocalTime> parse(String)` with the contract's `TimeOfDay` pattern | FR-036 |
| `services/mapper/DraftContentMapper` | MapStruct (`componentModel = "spring"`, as CDKS `QueryMapper`): contract `DraftContent` → domain `SubmissionContent`, dropping read-only fields (`caseUrn`, `name`, `changeType`, `previousText`) | FR-025, FR-026 |
| `domain/Submission` | JPA entity for `submission` (§5.1); implements `Persistable<UUID>` so `persist` is used for new rows | FR-037 |
| `domain/SubmissionStatus`, `domain/SubmissionPriority` | Enums mapped to `submission_status_enum`, `submission_priority_enum` | — |
| `domain/SubmissionEmail`, `domain/SubmissionEmailId` | Read-only (`@Immutable`) entity for `submission_email` with `@EmbeddedId` (as CDKS `CaseQueryStatusId`) | FR-005 |
| `domain/EmailStatus`, `domain/EmailRoute` | Enums for `submission_email_status_enum`, `submission_email_route_enum` | — |
| `domain/content/SubmissionContent`, `ContentCase`, `ContentDefendant`, `ContentOffence`, `ContentApplication` | Records for the jsonb tree, `schemaVersion` 1 (§5.2); `toString()` overridden to print IDs only | FR-037, NFR-001 |
| `repo/SubmissionRepository` | Spring Data JPA, queries in §5.3 | — |
| `repo/SubmissionEmailRepository` | `JpaRepository<SubmissionEmail, SubmissionEmailId>` | FR-005 |
| `clients/common/CQRSClientProperties` | `@ConfigurationProperties("cqrs.client")` record: `baseUrl`, `connectTimeoutMs`, `readTimeoutMs`, `headers.cjsCppuid` (as CDKS) | — |
| `clients/hearing/HearingClient`, `HearingClientImpl`, `HearingClientConfig` | `Optional<HearingSnapshot> getHearing(UUID hearingId, String userId)` (`userId` as CDKS); config record `cqrs.client.hearing` (`getHearingPath`, `getHearingAcceptHeader`) | FR-020, FR-027 |
| `clients/hearing/dto/HearingResponse`, `HearingSnapshot` | `HearingResponse`: the response subset (§6.2) as nested records in one file; unknown fields ignored (Jackson 3 default). `HearingSnapshot`: what the service uses, IDs only, with nested `DayLocation`, `DefendantView`, `ApplicationView` | FR-021 |
| `clients/hearing/mapper/HearingDtoMapper` | DTO → `HearingSnapshot` (sitting days as Europe/London dates, court centre and room fallback, keys of §6.3). Name and URN rules are added by Story 4 | FR-021 |
| `clients/referencedata/ReferenceDataClient`, `ReferenceDataClientImpl`, `ReferenceDataClientConfig` | `List<ReasonForUse> getReasonsForUse(LocalDate date)` as the system user | FR-032 |
| `clients/referencedata/dto/*` | `ReasonsForUseResponse`, `ReasonForUseEntry` (proposed §5.1 shape) | FR-032 |
| `clients/config/ClientsConfig` | CDKS's `CdkClientsConfig` and `ExternalClientsConfig` in one class: `@EnableConfigurationProperties`; the `cqrsRestClient` bean; registers each client bean once (CDKS registers `HearingClientImpl` both as `@Component` and `@Bean`; not copied) | — |
| `http/RestClientFactoryConfig` | As CDKS: pooled Apache HttpClient 5 (a `CloseableHttpClient` per `RestClient` with automatic retries off; since CRA-499, after the PR #16 review, **each client has its own pool**, because the connect timeout is a pool setting, and the factory bean closes the clients it built on shutdown; the pool size and idle eviction are `cqrs.client.pool.*` settings since the PR #17 review) and `RestClientFactory.build(baseUrl, defaultHeaders, connectTimeout, readTimeout)` with the static `RestClient.builder()`; CDKS's payload debug-logging option is left out (ADR-011) | NFR-003 |
| `http/CorrelationIdInterceptor` | Copies the inbound `CPPCLIENTCORRELATIONID` (sanitised as CDKS `CorrelationIds.sanitise`: `[A-Za-z0-9._:-]{1,64}`) to outbound calls; generates none, writes no MDC | — |
| `config/TimeConfig` | `Clock` bean (UTC) and the business zone `Europe/London` | OQ-014 |
| `util/EntityTags` | Parses `If-Match` and formats `ETag` (ADR-008) | FR-011, FR-012 |

---

## 5. Domain and persistence

### 5.1 `Submission` entity — maps `V1001` exactly (`ddl-auto: validate`)

| Column (V1001) | Type | Field | Mapping |
|---|---|---|---|
| `id` | UUID PK | `UUID id` | `@Id`; assigned by the service (`UUID.randomUUID()`); `Persistable.isNew()` from a transient flag so Spring Data persists instead of merging (no extra `SELECT`) |
| `submission_id` | UUID NOT NULL | `UUID submissionId` | `updatable = false` |
| `hearing_id` | UUID NOT NULL | `UUID hearingId` | `updatable = false` |
| `hearing_day` | DATE NOT NULL | `LocalDate hearingDay` | `updatable = false` |
| `submission_version` | INTEGER NULL | `Integer submissionVersion` | null while `DRAFT` (check constraint) |
| `status` | `submission_status_enum` NOT NULL | `SubmissionStatus status` | `@Enumerated(STRING)` + `@JdbcTypeCode(SqlTypes.NAMED_ENUM)` + `columnDefinition = "submission_status_enum"` (as CDKS `CaseDocument.ingestionPhase`) |
| `based_on_id` | UUID NULL FK | `UUID basedOnId` | plain column, no JPA relationship (CLAUDE.md) |
| `row_version` | INTEGER NOT NULL | `Integer rowVersion` | `@Version` (ADR-010); first save persists `1` explicitly |
| `priority` | `submission_priority_enum` NULL | `SubmissionPriority priority` | as `status` |
| `announced_time` | TIME NULL | `LocalTime announcedTime` | typed copy, `NULL` unless the entered value is a valid `HH:mm` (ADR-001) |
| `reason_for_use` | VARCHAR(50) | `String reasonForUse` | `length = 50` (contract `maxLength` 50) |
| `reason_for_use_text` | VARCHAR(200) | `String reasonForUseText` | `length = 200` (ADR-003) |
| `content` | JSONB NOT NULL | `SubmissionContent content` | `@JdbcTypeCode(SqlTypes.JSON)`, `columnDefinition = "jsonb"` |
| `court_centre_id` | UUID NOT NULL | `UUID courtCentreId` | ADR-005 |
| `court_room_id` | UUID NOT NULL | `UUID courtRoomId` | ADR-005 |
| `updated_at` | TIMESTAMPTZ NOT NULL | `Instant updatedAt` | set by the service from `Clock`, **truncated to microseconds** so the save response equals what a load reads back (AC-019) |
| `updated_by` | UUID NOT NULL | `UUID updatedBy` | the caller's `CJSCPPUID` |
| `submitted_at`, `submitted_by` | TIMESTAMPTZ, UUID NULL | `Instant submittedAt`, `UUID submittedBy` | read only in this ticket |

`SubmissionEmail` maps every `submission_email` column (so validation passes), read only, with
`SubmissionEmailId(submissionId, submissionVersion)`.

### 5.2 `content` (jsonb), `schemaVersion` 1

```json
{
  "schemaVersion": 1,
  "announcedTime": "10:45",
  "cases": [
    { "caseId": "…", "defendants": [
      { "defendantId": "…", "selected": true, "offences": [
        { "offenceId": "…", "number": "1", "title": "…", "wording": "…", "text": "…" } ] },
      { "defendantId": "…", "selected": false, "offences": [] } ] } ],
  "applications": [
    { "applicationId": "…", "title": "…", "subjectDefendantId": "…", "linkedCaseIds": ["…"],
      "text": "…", "offences": [ { "offenceId": "…", "number": "1", "title": "…", "text": "…" } ] } ]
}
```

- Arrays keep the order sent (FR-019). No `caseUrn` or `name` (ADR-006). No `changeType` or
  `previousText` (written by submit later, §4.3).
- `announcedTime` is the value as entered, absent when not sent (ADR-001). `priority` and
  `reasonForUse` live in their columns only.
- The records are annotated `@JsonInclude(NON_NULL)` and `@JsonIgnoreProperties(ignoreUnknown =
  true)` so a later `schemaVersion` can add fields without breaking reads of older rows.

### 5.3 Repository queries

`SubmissionRepository extends JpaRepository<Submission, UUID>`:

| Method | Purpose | Index used |
|---|---|---|
| `Optional<Submission> findByHearingIdAndHearingDayAndStatus(UUID, LocalDate, SubmissionStatus)` with `DRAFT` | The day's draft | `idx_sub_hearing_id_hearing_day_submission_id` (or the partial `ux_sub_one_draft_per_hearing_day`) |
| `Optional<Submission> findFirstByHearingIdAndHearingDayAndStatusOrderBySubmissionVersionDesc(UUID, LocalDate, SubmissionStatus)` with `SUBMITTED` | Latest version (dormant) | `uq_sub_hearing_day_version` |
| `@Query("select s.submissionVersion from Submission s where s.id = :id") Optional<Integer> findSubmissionVersionById(UUID id)` | `basedOnVersion` from `based_on_id` (dormant) | PK |

Updates go through the managed entity: Hibernate issues

```sql
UPDATE submission
   SET content = ?, priority = ?, announced_time = ?, reason_for_use = ?, reason_for_use_text = ?,
       court_centre_id = ?, court_room_id = ?, updated_by = ?, updated_at = ?, row_version = ?
 WHERE id = ? AND row_version = ?
```

- 0 rows → `ObjectOptimisticLockingFailureException` → `DraftChangedException` (FR-012). The
  writer only loads a `DRAFT` row in the same transaction, and every change to a row bumps
  `row_version`, so a `SUBMITTED` row is never updated by save (FR-017). `id`, `submission_id`,
  `hearing_id`, `hearing_day` and `based_on_id` are never changed (FR-015).
- `SubmissionEmailRepository.findById(new SubmissionEmailId(submissionId, version))` for
  `latestVersion.notificationStatus` (dormant).

### 5.4 Inserts

- **First save** (`NOT_STARTED`, If-Match `0`): the writer persists a new `Submission` with new
  `id` and `submission_id`, `status DRAFT`, `submission_version NULL`, `based_on_id NULL`,
  `row_version 1`, then `flush()` inside the transaction so the unique index is checked before
  commit (FR-013). It uses `EntityManager.persist` (or a `Persistable<UUID>` entity), not Spring
  Data `save()`: with a non-null `@Version`, `save()` would treat the row as existing and merge
  (ADR-010).
- **First save after a submit** (dormant, `SUBMITTED`, If-Match = latest `row_version`): same, with
  the latest version's `submission_id`, `based_on_id` = its `id`, `row_version` = its `row_version
  + 1` (FR-016, AC-020).
- `DataIntegrityViolationException` whose cause (`org.hibernate.exception.ConstraintViolationException`)
  names `ux_sub_one_draft_per_hearing_day` or `ux_sub_one_draft_per_submission` → the transaction
  has rolled back; `SubmissionService` (outside it) reads the day again and throws
  `DraftChangedException` with the winner's `updated_by` / `updated_at` (FR-014, AC-017). Any other
  constraint → rethrown → 500.

---

## 6. Hearing client

### 6.1 Call

| Item | Value |
|---|---|
| Action | `hearing.get.hearing` (`hearing-query-api.raml`, `/hearings/{hearingId}`) |
| Request | `GET {CP_UD_BASE_URL}/hearing-query-api/query/api/rest/hearing/hearings/{hearingId}` |
| Headers | `Accept: application/vnd.hearing.get.hearing+json` (outbound vendor type is allowed, constraint in 01), `CJSCPPUID: <caller>` (header name from `cqrs.client.headers.cjs-cppuid`, as CDKS), `CPPCLIENTCORRELATIONID` when the inbound request had one |
| Configuration | `src/main/resources/application-clients.yml` (`cqrs.client.*`, as CDKS), imported by `application.yaml` (§15) |
| Timeouts | the gateway client's: connect 2 s, read 5 s (`CP_UD_CQRS_CONNECTION_TIMEOUT_MS`, `CP_UD_CQRS_READ_TIMEOUT_MS`, as CDKS's `cqrs.client` keys); **no retry** (HttpClient 5 automatic retries switched off; nothing else wraps it) |
| Calls | exactly one per load and per save (FR-020, AC-024) |

### 6.2 DTO subset (`clients/hearing/dto/HearingResponse`, nested records, unknown fields ignored)

Only what the hearing check compares and what a save stores (CRA-497: "map only what we need, as
CDKS"). Every other field of the answer is ignored when read and never held.

```
HearingResponse { Hearing hearing }
Hearing { UUID id; String jurisdictionType; CourtCentre courtCentre; List<HearingDay> hearingDays;
          List<ProsecutionCase> prosecutionCases; List<CourtApplication> courtApplications }
CourtCentre { UUID id; UUID roomId }
HearingDay { Instant sittingDay; Boolean isCancelled; UUID courtCentreId; UUID courtRoomId }
ProsecutionCase { UUID id; List<Defendant> defendants }
Defendant { UUID id; UUID masterDefendantId; List<Offence> offences }
Offence { UUID id }
CourtApplication { UUID id; Subject subject; List<CourtApplicationCase> courtApplicationCases;
                   CourtOrder courtOrder }
Subject { MasterDefendant masterDefendant }   MasterDefendant { UUID masterDefendantId }
CourtApplicationCase { UUID prosecutionCaseId; List<Offence> offences }
CourtOrder { List<CourtOrderOffence> courtOrderOffences }   CourtOrderOffence { UUID prosecutionCaseId; Offence offence }
```

Field names follow the hearing schema (`hearing.get.hearing.json` → core `hearing.json`;
`HearingDay` entity has `sittingDay`, `isCancelled`, `courtCentreId`, `courtRoomId`). Only IDs are
needed from offences: number, title and wording are taken as the UI sends them (FR-026).

**Names and URNs (added by CRA-499, for the load response):** `ProsecutionCase` also reads
`prosecutionCaseIdentifier { caseURN; prosecutionAuthorityReference }`, and `Defendant` reads
`personDefendant.personDetails { firstName; lastName }` and `legalEntityDefendant.organisation { name }`.
The records holding them override `toString()` (NFR-001).

### 6.3 `HearingDtoMapper` → `HearingSnapshot`

`HearingSnapshot(hearingId, magistrates, sittingDays, cases, applications, caseUrns)`; its
`toString()` and `DefendantView`'s print IDs only. A missing list reads as empty; entries without an
ID are skipped.

| Snapshot field | Rule |
|---|---|
| `magistrates` | `jurisdictionType` equals `MAGISTRATES` (ADR-007); missing or anything else is not Magistrates' |
| `sittingDays` | `Map<LocalDate, DayLocation>`: for each `hearingDays[]` with `isCancelled` not `true`, `sittingDay` converted to a Europe/London date (ADR-004); the first entry of a date wins |
| `DayLocation` | that entry's `courtCentreId`/`courtRoomId`, each falling back to `courtCentre.id`/`courtCentre.roomId` (ADR-005); `null` where neither has one, never invented |
| `cases` | `caseId` → (the case's `defendants[].id` → `DefendantView(masterDefendantId, displayName, offenceIds)`) |
| `caseUrns` | `caseId` → `caseURN`, else `prosecutionAuthorityReference` (SPI cases); a case with neither is absent |
| `applications` | `applicationId` → `ApplicationView(subjectMasterDefendantId, linkedCaseIds, clonedOffenceIds)`; `subjectMasterDefendantId` = `subject.masterDefendant.masterDefendantId`; `linkedCaseIds` = `courtApplicationCases[].prosecutionCaseId` ∪ `courtOrder.courtOrderOffences[].prosecutionCaseId`; `clonedOffenceIds` = `courtApplicationCases[].offences[].id` ∪ `courtOrder.courtOrderOffences[].offence.id` (ADR-006; confirm on SIT, LLD §10 "Data to check on SIT") |

A defendant's `displayName` = `firstName` + space + upper-cased `lastName` (Locale.UK), as the
contract example "Sam SAMPLE", else `organisation.name`, else `null` (CRA-499).

**Checked against a sample `hearing.get.hearing` response (supplied by the requester, 23 Dec 2026;
structure and IDs compared only, no values copied).** It is a Magistrates' plea hearing with
three cases, four defendants, one sitting day and two applications, one of them an active order
breach (`COMMISSION_OF_NEW_OFFENCE_BREACH`). It confirms:
- `hearing.jurisdictionType` is `MAGISTRATES` (ADR-007).
- `hearingDays[]` has `sittingDay` (an instant, `…T09:00:00.000Z`), `isCancelled`, `courtCentreId`
  and `courtRoomId`, and `hearing.courtCentre` has `id` and `roomId` (ADR-004, ADR-005).
- `prosecutionCases[].prosecutionCaseIdentifier.caseURN`, and
  `defendants[].personDefendant.personDetails.firstName`/`lastName` (all four are people).
- A case defendant's `id` can differ from its `masterDefendantId` (one of the four does). Case
  defendants are therefore matched by `id`, and an application's subject by
  `subject.masterDefendant.masterDefendantId`, never by `subject.id`, which also differs.
- Both applications' `courtApplicationCases[].prosecutionCaseId` are cases of this hearing, so
  ADR-006 rule 5 keeps them (as OQ-025, now resolved, says).
- The breach application's cloned offence sits in `courtOrder.courtOrderOffences[].offence`, and
  `courtApplicationCases[].offences` is absent. **Its `offence.id` is the same ID as an offence
  under a case defendant**, so one offence ID can appear twice in a tree, once under the defendant
  and once under the application, each with its own text (CRA-422 AC7). Offence IDs are checked
  within their scope (that defendant, that application) and must never be required to be unique
  across the tree.

The WireMock body `hearing-magistrates.json` (§16) **is** this sample: every field and ID kept, with names, dates of birth, addresses, postcodes, the email, the arrest summons number, URNs and case references and offence wording replaced by synthetic values, and the hearing ID set to H1.

### 6.4 Failure mapping (ADR-004)

| Hearing answer | Service outcome |
|---|---|
| `200` with a `hearing` object | `Optional.of(snapshot)` |
| `200` with `{}` / no `hearing`, or `404` | `Optional.empty()` → load `502 DEPENDENCY_FAILED`, save `422 HEARING_DAY_NOT_FOUND` (ADR-004) |
| `403` | `DependencyAccessDeniedException` → `403 DEPENDENCY_ACCESS_DENIED`, body with no hearing data (AC-033) |
| read or connect timeout, connection refused (`ResourceAccessException`) | `DependencyUnavailableException(HEARING)` → `503 HEARING_UNAVAILABLE` (AC-034) |
| `401`, other `4xx`, `5xx`, unparseable body, `hearing` without `id` | `DependencyFailedException(HEARING)` → `502 DEPENDENCY_FAILED` (AC-034) |

Logged at WARN with hearing ID, outcome and HTTP status only; never the response body.

---

## 7. Reference data client (reasons for use)

| Item | Value |
|---|---|
| Action | `referencedata.query.unstructured-draft-reasons` (proposed, §5.1 change 2, TC-8) |
| Request | `GET {CP_UD_BASE_URL}/referencedata-query-api/query/api/rest/referencedata/unstructured-draft-reasons?date={Europe/London today}` |
| Headers | `Accept: application/vnd.referencedata.query.unstructured-draft-reasons+json`, `CJSCPPUID: <UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID>` (never the caller's, AC-039) |
| Response (proposed) | `{ "unstructuredDraftReasons": [ { "id", "reasonCode", "reasonText", "subReason", "seqNo", "includeInNotifications", "validFrom", "validTo" } ] }`; `subReason` is an array of strings in display order, present only for a reason that has sub reasons (`MANDATED_HIGH_RISK_RESULT`) — wrapper and field names are the one class to change when TC-8 confirms them |
| Timeouts | the gateway client's (`cqrsRestClient`, as CDKS: one client for every CP context API): connect 2 s, read 5 s; no retry; **not cached** (§5, §8) |
| Failures | timeout or connection failure → `503 DEPENDENCY_UNAVAILABLE`; any non-`200`, unparseable body, entry without `reasonCode` → `502 DEPENDENCY_FAILED` (AC-042). A `403` or `404` means our system user or the dataset is not set up, so it is 502, not a user-facing 403 |

`ReasonForUseService.check(code, exemption)` (ADR-003):

1. `code` absent or blank → `REASON_REQUIRED` (`field: reasonForUse`), no call (FR-031, AC-038).
2. `code` equals the exemption (the day's `DRAFT` row's `reason_for_use`; dormant: the latest
   version's when the save starts the draft from it) → accepted with the stored wording, **no
   call** (FR-032, AC-040; NFR-002 allows none).
3. `CP_UD_REASONS_VALIDATION_ENABLED=false` → accepted, wording `NULL`, no call.
4. Otherwise one call for today: code in the list → accepted with its `reasonText`; not in it →
   `REASON_INVALID` (`field: reasonForUse`) (AC-039, AC-041).

---

## 8. Operation algorithms

### 8.1 `getSubmission` (workflow 1, §4.1)

| Step | What | Outcome on failure |
|---|---|---|
| L1 | Filters; binding of `hearingId` (UUID) and `hearingDay` (ISO date) | 401/403 (filters); 400 `INVALID_REQUEST` |
| L2 | `HearingCheckService.hearing(hearingId, caller)` (the client call; the snapshot is held for L4 and L5) | 403 / 502 / 503; not found → 502 `DEPENDENCY_FAILED` (ADR-004) |
| L3 | `SubmissionQueryService.currentState(hearingId, hearingDay)` | — |
| L4 | If a draft (or, dormant, latest version) exists: its content goes through `HearingCheckService.check(snapshot from L2, hearingDay, content, LOAD)` (no second call); removals logged; **nothing written** (FR-007, AC-007) | — |
| L5 | `SubmissionStateMapper.toState` (§10) | — |
| L6 | `200`, `ETag: "<draftVersion>"` | — |

No reference data call on load (NFR-002).

### 8.2 `saveDraft` (workflow 2, §4.2) — order of checks (ADR-008)

| Step | What | Outcome on failure | FR / AC |
|---|---|---|---|
| S1 | Filters | 401 / 403 / 415 / 406 | FR-040, AC-049 |
| S2 | Binding: `If-Match` absent → `MissingRequestHeaderException` → **428**; path or body malformed → 400 | 428 `PRECONDITION_REQUIRED`; 400 | FR-011, FR-028; AC-011, AC-035 |
| S3 | `EntityTags.parseIfMatch` (blank → 428; unusable value → "never matches") | 428 | FR-011, ADR-008 |
| S4 | `DraftStructureValidator` on the tree **as sent** | 400 `INVALID_REQUEST` | FR-029, AC-036 |
| S5 | `HearingCheckService.hearing` as the user | 403 / 502 / 503; empty → recorded as `HEARING_DAY_NOT_FOUND` for S7 | FR-020, FR-027; AC-024, AC-033, AC-034 |
| S6 | `currentState`; compare If-Match with `currentVersion()` (`0` / draft `row_version` / latest version `row_version`) | 409 `DRAFT_CHANGED` (+ `updatedBy`/`updatedAt` when a row exists) | FR-012; AC-012, AC-013 |
| S7 | `DraftRulesValidator`: `HEARING_DAY_NOT_FOUND` (no snapshot, or the day does not sit — **every** save, §4.2 "a request fails only when the hearing no longer sits that day"); `NOT_MAGISTRATES_HEARING` (first save only, snapshot present); `TEXT_TOO_LONG` per field on the tree as sent; `REASON_REQUIRED`; then `ReasonForUseService` for `REASON_INVALID` | collected | FR-013, FR-030, FR-031, FR-032 |
| S8 | Any errors from S7 → one 422 `RULES_FAILED` with all of them | 422 | FR-034, AC-043 |
| S9 | `HearingCheckService.check(snapshot from S5, hearingDay, request content, SAVE)` (no second call); removals logged | — | FR-021 to FR-024 |
| S10 | Court centre and room for the day (ADR-005); `AnnouncedTimes.parse` | 502 when no room | FR-013, FR-036 |
| S11 | `SubmissionWriter`: persist (first save, or dormant after-submit) or update of the managed entity (`@Version`) | 409 on unique index or optimistic lock failure | FR-013 to FR-017; AC-014, AC-017 |
| S12 | Assemble from the written values + snapshot + the latest version read in S6 (no second read) | — | FR-010, AC-019 |
| S13 | `200`, `ETag: "<new row_version>"` | — | FR-010 |

Nothing in S1 to S13 writes `submission_email`, an outbox row or a task (FR-018, AC-022).

### 8.3 If-Match and ETag (`util/EntityTags`, ADR-008)

- `format(n)` → `"n"` (strong). `ResponseEntity.eTag(...)` is given the quoted value.
- `parseIfMatch(raw)`: trim; blank → `PreconditionRequiredException` (428); `^"(\d{1,9})"$` or
  `^(\d{1,9})$` → that integer; anything else (`W/"6"`, `*`, a list, letters, more than 9 digits)
  → `OptionalInt.empty()`, which never equals the current version → 409.
- A `409` on a `NOT_STARTED` day (If-Match not `0`) has no `updatedBy` / `updatedAt` (they are
  absent, FR-039).

---

## 9. Hearing check algorithm (LLD §4.2; ADR-006)

Input: the tree (stored content on load, request content on save), the `HearingSnapshot`.
Output: the filtered tree and a list of removals `(kind, itemId, reason)`. Pure, no I/O, the same
code for load and save, so a load after a save shows exactly what the save stored (AC-019).

1. **No snapshot** (hearing not found): never reached — load has already answered 502 and save 422
   (ADR-004). The check never treats a missing hearing as "everything removed".
2. **Cases, in order.** For each case: not in `snapshot.cases` → remove (`CASE`), with its
   defendants and offences.
3. **Defendants, in order**, within a kept case: `defendantId` not among that case's defendants
   (the case's defendant ID, not the master defendant ID, AC-025) → remove (`DEFENDANT`).
4. **Offences**, for a kept, selected defendant: `offenceId` not under that defendant → remove
   (`OFFENCE`) (AC-026). An unselected defendant keeps `offences: []`.
5. **Selected defendant left with no offences** → set `selected: false` (`DEFENDANT_UNSELECTED`).
6. **Case left with no selected defendant** (no defendants at all, or only unselected ones) →
   remove the case (`CASE`) with its remaining unselected defendants (§4.2 "a case left with no
   defendants is removed"; extended to "no selected defendant" so the stored tree keeps the 3.3
   structure rules).
7. **Selection sets** from what is left: `C` = IDs of kept cases; `M` = `masterDefendantId` (from the
   snapshot) of every kept selected defendant.
8. **Applications, in order.** Remove (`APPLICATION`, with its cloned offences) when any of:
   `applicationId` not in `snapshot.applications`; the request's `subjectDefendantId` is not the
   snapshot's subject master defendant ID, or is not in `M` (AC-028); any `linkedCaseIds` entry is
   not in `C` (a linked case removed by step 2 or 6, or not selected, AC-027, AC-029); any
   `linkedCaseIds` entry is not one of the snapshot's linked cases for that application.
9. **Cloned offences** of a kept application: `offenceId` not in the snapshot's cloned offence IDs
   for it → remove (`CLONED_OFFENCE`). An application left with no cloned offences is kept (the
   contract allows none).
10. **Empty tree** (no cases, no applications) after filtering → kept and stored as empty; the save
    succeeds (OQ-012; `NOTHING_TO_SUBMIT` is a submit rule, §3.4). `rules.canSubmit` is then
    `false` (§10).
11. **Never add.** Items in the hearing but not in the tree are not added (OQ-022); the UI renders
    from its hearing store.
12. **Logging** (FR-024, AC-030): one INFO line per removal:
    `hearing check removed kind={} itemId={} reason={} hearingId={} hearingDay={} submissionId={} operation={}`
    and one summary line per request with the counts. IDs and enum values only.

Order is preserved throughout: filtering removes elements from lists, never reorders (FR-019,
AC-023).

---

## 10. State assembly (`SubmissionStateMapper`; ADR-002)

`daySits` = `snapshot.sittingDays` contains `{hearingDay}`. `treeEmpty` = no cases and no
applications after filtering. `sending` = latest version's `email_status` is `SENDING` (dormant).

| | `NOT_STARTED` | `DRAFT` (before submit, or updating) | `SUBMITTED` (dormant) |
|---|---|---|---|
| Condition | no rows for (hearing, day) | a `DRAFT` row | no `DRAFT`, ≥ 1 `SUBMITTED` |
| `submissionId` | absent | row's `submission_id` | latest's `submission_id` |
| `draft.draftVersion` | `0` | `row_version` | latest's `row_version` |
| `draft.basedOnVersion` | absent | `submission_version` of `based_on_id`, absent when null | latest's `submission_version` |
| `draft.hasUnsubmittedChanges` | `false` | `true` | `false` |
| `draft.updatedBy` / `updatedAt` | absent | row's | latest's |
| `draft.reasonForUse` / `priority` | absent | row's columns | latest's columns |
| `draft.announcedTime` | absent | `content.announcedTime` (raw) | `content.announcedTime` of the latest |
| `draft.cases` / `applications` | `[]` / `[]` | filtered content, URNs and names from the snapshot | filtered content of the latest |
| `latestVersion` | absent | present if any `SUBMITTED` row | present |
| `rules.canEdit` | `daySits && magistrates` | `daySits` | `false` |
| `rules.canUpdate` | `false` | `false` | `daySits` |
| `rules.canSubmit` | `false` | `daySits && !treeEmpty && !sending` | `false` |
| `ETag` | `"0"` | `"<row_version>"` | `"<latest row_version>"` |

With the hearing sitting and a non-empty tree this gives the contract examples:
`NOT_STARTED` `{true,false,false}`, `DRAFT` `{true,false,true}`, `SUBMITTED` `{false,true,false}`
(AC-001, AC-004, AC-008). `latestVersion` (dormant): `version`, `submittedBy`, `submittedAt`,
`reasonForUse`, `reasonForUseText`, `priority` from the latest row; `notificationStatus` =
`email_status`; `sentAt` only when `SENT`, `failedAt` only when `FAILED_TO_SEND` (FR-005, AC-005,
AC-006). Fields without a value are left out (`default-property-inclusion: non_null`, and the
models are `@JsonInclude(NON_NULL)`; AC-048).

---

## 11. Validation

### 11.1 Malformed request (400 `INVALID_REQUEST`) — FR-028, FR-029

| Source | Covers |
|---|---|
| Jackson binding (Spring defaults: unknown properties ignored, ADR-012) | not JSON, wrong type, unknown `priority` |
| Bean Validation on the generated models (`@Valid @RequestBody`; `@NotNull`, `@Size` present in 0.0.3) | missing `offenceId`/`number`/`title`, missing application `title`/`subjectDefendantId`/`linkedCaseIds`/`offences`, missing `defendantId`/`selected`, `maxLength`/`maxItems`, `defendants` `minItems 1` |
| Path binding (`UUID`, `@DateTimeFormat(ISO.DATE)`) | non-UUID `hearingId`, `hearingDay` `2026-13-01` |
| `DraftStructureValidator` | at least one case or application; each case has a selected defendant; a selected defendant has an offence; an unselected defendant has none |

Gap: the generated `DraftContent` initialises `cases` and `applications` to empty lists, so a body
that omits one of them binds as if it were `[]` and `@NotNull` never fires. The structure rule
still refuses a body with neither; a body with only `applications` is accepted. Raised as OQ-026
for the contract repository (ADR-012).

### 11.2 Business rules (422 `RULES_FAILED`) — FR-030 to FR-034

| Code | `field` | Rule |
|---|---|---|
| `HEARING_DAY_NOT_FOUND` | absent | no snapshot, or no non-cancelled `hearingDays[]` entry for the day |
| `NOT_MAGISTRATES_HEARING` | absent | first save only, `jurisdictionType` not `MAGISTRATES` |
| `TEXT_TOO_LONG` | `cases[i].defendants[j].offences[k].text`, `applications[i].text`, `applications[i].offences[k].text` | `text.length() > 10000` (ADR-009), one error per field, indices into the request as sent |
| `REASON_REQUIRED` | `reasonForUse` | absent or blank |
| `REASON_INVALID` | `reasonForUse` | not valid today and not exempt |

`message` is fixed English text per code (for example "Result must be 10,000 characters or fewer",
"Select a reason for use"); `detail` is the fixed "The request breaks one or more business rules".
No request value is ever echoed (FR-034, NFR-001).

---

## 12. Error handling (`GlobalExceptionHandler`)

Every body is a contract model serialised as `application/problem+json` (the `Content-Type` is set
on the `ResponseEntity`, which Spring MVC uses as given), `type: about:blank`, `title` = the
status reason phrase, `status`, `code`, a fixed `detail`; never a stack trace or exception message
(`server.error.include-*: never` already set).

| Exception | Status | `code` | Model |
|---|---|---|---|
| `MissingRequestHeaderException` for `If-Match`, `PreconditionRequiredException` | 428 | `PRECONDITION_REQUIRED` | `CodedProblem` |
| `MethodArgumentTypeMismatchException` / `MissingRequestHeaderException` for `CJSCPPUID` (only reachable if the filter let it through) | 401 | `UNAUTHENTICATED` | `Problem` |
| `HttpMessageNotReadableException`, `MethodArgumentNotValidException`, `HandlerMethodValidationException`, `ConstraintViolationException`, `MethodArgumentTypeMismatchException`, `MissingRequestHeaderException` (other), `InvalidDraftException` | 400 | `INVALID_REQUEST` | `CodedProblem` |
| `DependencyAccessDeniedException` | 403 | `DEPENDENCY_ACCESS_DENIED` | `Problem` |
| `HttpMediaTypeNotAcceptableException` | 406 | `NOT_ACCEPTABLE` | `CodedProblem` |
| `DraftChangedException` | 409 | `DRAFT_CHANGED` | `ConflictProblem` (`updatedBy`, `updatedAt` when known) |
| `HttpMediaTypeNotSupportedException` | 415 | `UNSUPPORTED_MEDIA_TYPE` | `CodedProblem` |
| `RulesFailedException` | 422 | `RULES_FAILED` | `RulesProblem` with `errors[]` |
| `Exception` (catch-all) | 500 | `INTERNAL_ERROR` | `CodedProblem` |
| `DependencyFailedException` | 502 | `DEPENDENCY_FAILED` | `CodedProblem` |
| `DependencyUnavailableException` | 503 | `HEARING_UNAVAILABLE` or `DEPENDENCY_UNAVAILABLE` | `CodedProblem` |

Logging in the handler: 4xx at INFO/WARN with the code and the exception **class name only** (a
Jackson or validation message can quote request text); 500 at ERROR with the stack trace but
without the message of a binding exception. The filters' own 401/403/415/406 are unchanged.

---

## 13. Transactions and concurrency

- **No HTTP call inside a transaction.** Hearing and reference data are called from
  `SubmissionService`, which is not transactional. A connection is held only for the read
  (`SubmissionQueryService`, read-only) and the write (`SubmissionWriter`), each a few
  milliseconds; with virtual threads and a pool of 10 this keeps slow dependencies from exhausting
  the pool.
- **One synchronous flow, one write transaction per save** (NFR-002, ADR-010): persist + flush, or
  the update of the managed entity. Nothing else is written, and nothing is queued: the task manager
  is for submit's email, not save.
- **Optimistic locking:** the read in S6 rejects a stale `If-Match` early; the `@Version` check (and
  the unique index for inserts) is the real guard against the race between S6 and S11 (§3.5). No
  pessimistic lock, no `SELECT … FOR UPDATE`.
- **Submitted rows never change** (FR-017): the writer loads only the `DRAFT` row, and any change to
  a row bumps `row_version`; `V1001` has no trigger; the service enforces it, as LLD §2 and
  CLAUDE.md say.
- **Isolation:** default `READ COMMITTED` is enough: correctness comes from the version check and
  the unique indexes, not from the read.

---

## 14. Task manager

**Neither operation uses cp-task-manager, and this ticket adds no dependency on it.** A save
writes one `submission` row and nothing else; no outbox message, no task, no Service Bus message
(FR-018). cp-task-manager arrives with **submit** (workflow 3, §4.3 step 9, §6): the submit
transaction will insert the `submission_email` row, the outbox row and the `VersionSubmitted` task,
and the email and send-window-check tasks run from it, the way CDKS uses
`uk.gov.hmcts.cp.taskmanager.service.ExecutionService` to queue its ingestion tasks
(`services/JobManagerService`, `jobmanager/**`). The outbox and task tables belong to the library's
own migrations, not to `V100x` (CLAUDE.md Database Rules).

---

## 15. Configuration

Outbound client settings live in `src/main/resources/application-clients.yml`, imported by
`application.yaml` (`spring.config.import: optional:classpath:application-clients.yml`), as CDKS
keeps them. Environment keys start with `CP_UD_`; values here are placeholders or non-secret
defaults.

```yaml
# application-clients.yml (CRA-497)
cqrs:
  client:
    base-url: ${CP_UD_BASE_URL:http://localhost:8080}   # existing key, already used for usersgroups
    connect-timeout-ms: ${CP_UD_CQRS_CONNECTION_TIMEOUT_MS:2000}
    read-timeout-ms: ${CP_UD_CQRS_READ_TIMEOUT_MS:5000}
    pool:                                                  # each client's own pool (CRA-499, PR #17 review)
      max-total: ${CP_UD_CQRS_POOL_MAX_TOTAL:200}
      max-per-route: ${CP_UD_CQRS_POOL_MAX_PER_ROUTE:50}
      idle-eviction-ms: ${CP_UD_CQRS_POOL_IDLE_EVICTION_MS:180000}
    headers:
      cjs-cppuid: ${CP_UD_CJSCPPUID_HEADER:CJSCPPUID}       # as CDKS's CP_CDK_CJSCPPUID_HEADER
    hearing:
      get-hearing-accept-header: "application/vnd.hearing.get.hearing+json"
      get-hearing-path: "/hearing-query-api/query/api/rest/hearing/hearings/{hearingId}"
    referencedata:                                         # Story 6
      reasons-path: /referencedata-query-api/query/api/rest/referencedata/unstructured-draft-reasons
      reasons-accept-header: application/vnd.referencedata.query.unstructured-draft-reasons+json
```

```yaml
# application.yaml (Story 6)
unstructured-drafts:
  business-zone: Europe/London
  reasons-validation-enabled: ${CP_UD_REASONS_VALIDATION_ENABLED:false}  # ADR-003, temporary
```

| Key | Required in Flux | Notes |
|---|---|---|
| `CP_UD_BASE_URL` | already present | gateway base for usersgroups, hearing and reference data |
| `UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID` | **already in Flux** | the System Users member the service uses for reference data (§4.9). Read as CDKS reads `CASEDOCUMENTKNOWLEDGE_SYSTEM_USER_ID`: `util/EnvironmentUtil.getSystemUserId(Environment)`, at the point of the call, `IllegalStateException` if missing or not a UUID. A platform-set key, so it keeps its own name (not `CP_UD_`) |
| `CP_UD_REASONS_VALIDATION_ENABLED` | **no** (default `false`); set `true` per environment once TC-8 is live there | ADR-003 |
| `CP_UD_CQRS_CONNECTION_TIMEOUT_MS`, `CP_UD_CQRS_READ_TIMEOUT_MS` | optional | defaults 2000 and 5000 ms, as above (CDKS's `CP_CDK_CQRS_*` with this service's prefix) |
| `CP_UD_CQRS_POOL_MAX_TOTAL`, `CP_UD_CQRS_POOL_MAX_PER_ROUTE`, `CP_UD_CQRS_POOL_IDLE_EVICTION_MS` | optional | each client's pool: defaults 200, 50 and 180000 ms (CDKS hard-codes these; settings here since the PR #17 review) |
| `CP_UD_CJSCPPUID_HEADER` | optional | default `CJSCPPUID` (CDKS sets `CP_CDK_CJSCPPUID_HEADER: CJSCPPUID` in `cpp-aks-deploy`; not needed here) |

Paths, media types and the zone are code-level constants in YAML, not environment keys. Tests set
`UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID` in `src/test/resources/application.properties` (loaded beside the main `application.yaml`,
does not shadow it); `docker-compose.yml` sets `UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID` to the WireMock System Users member
`22222222-2222-4222-8222-222222222222`.

**System user pattern, as CDKS.** CDKS keeps the ID in `util/EnvironmentUtil`
(`getSystemUserId(Environment)` reads `CASEDOCUMENTKNOWLEDGE_SYSTEM_USER_ID`) and passes it to its
clients as the `userId` argument, which `HearingClientImpl` sends as `CJSCPPUID`. This service does
the same: `util/EnvironmentUtil.getSystemUserId(Environment)` reads `UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID`, and the caller passes it
as the client's `userId`. Every client method takes the `userId` it should call as, exactly as CDKS's
`HearingClient` does. Who calls as whom is decided by the service, per the LLD: hearing as the user
(§4.2, §5: its access rules must apply), reference data reasons as the system user (§5).
The Flux entries (`cpp-flux-config`, `apps/base/services/unstructured-drafts-service/` and the stack
overlays) must be merged **before** this service change, because a push to `main` deploys.

---

## 16. WireMock stubs (`docker/wiremock`, shared by the ITs and local compose; synthetic data only)

Existing, unchanged: `usersgroups-permissions-cpr-user.json` (`1111…`, CPR permission),
`usersgroups-permissions-system-user.json` (`2222…`, System Users),
`usersgroups-permissions.json` (any other user, no permissions).

Hearing stub (CRA-497), matched on `urlPath`
`/hearing-query-api/query/api/rest/hearing/hearings/7f1c2a4e-0000-4000-8000-000000000001`, `Accept`
`application/vnd.hearing.get.hearing+json` and any `CJSCPPUID`:

| File | Hearing ID | Answer | Used by |
|---|---|---|---|
| `hearing-magistrates.json` | `7f1c2a4e-0000-4000-8000-000000000001` (H1, the ID `StubControllersIT` and `container-smoke.sh` already use) | 200; the SIT sample answer (§6.3) with synthetic personal values: `MAGISTRATES`; one day, 2026-08-13 sitting, with its court centre and room; three cases (case 1: a defendant whose `id` differs from its `masterDefendantId` M1; case 2: two defendants with three offences each; case 3: M1 itself); a breach application (subject M1, linked to cases 1 and 3, cloned offence in `courtOrder.courtOrderOffences` = case 3's offence) and an application within proceedings (subject case 2's second defendant, linked to case 2, no cloned offences) | `HearingCheckIT`; later ITs (Stories 4, 5, 7) |

`HearingFixture` (`src/test/java/.../support`) names its IDs for the tests. The failure answers
(`{}`, 404, 403, 401, 400, 500, 503, unparseable, a `hearing` without `id`, slow answer, dropped
connection, nothing listening) are stubbed per test in `HearingClientImplTest` through the
`WireMockServer` API, not as files. A story that needs one of them through the whole application
(Stories 4 and 5: Crown, not sitting, not found, forbidden, timeout, error, unparseable, no room,
BST edge) adds that file then, for a hearing ID of its own (`…0002` to `…000c`, as
`04-test-specs.md` §2.3 lists).

New reference data stub: `referencedata-unstructured-draft-reasons.json` — `urlPath` as §7, any
`date`, header `CJSCPPUID` equal to `2222…` → 200 with the four CRA-485 entries of §5.1;
priority-5 fallback for any other `CJSCPPUID` → 403 (proves the caller's ID is never used,
AC-039). Retired-reason (AC-040, AC-041), timeout and 500 (AC-042) cases are stubbed per test
through the `WireMockServer` API at a higher priority, so the files stay a working local stack.
Concurrency ITs (AC-014, AC-017) need no stub beyond `hearing-magistrates.json`.

---

## 17. Logging, metrics, audit, security

- **Logging (NFR-001):** IDs, outcomes, codes and counts only. Never result text, offence wording,
  titles, names, URNs or reason wording. Contract models (Lombok `toString` prints every field),
  content records and hearing DTOs are never logged; content and name-holding records override
  `toString()`. Keep `org.hibernate.orm.jdbc.bind` below TRACE (it would print `content`). The
  client debug logging of payloads is not added.
- **Metrics:** `http.server.requests` comes from Spring's observation support. Outbound calls
  use the static `RestClient.builder()` as CDKS (ADR-011, as amended), so they get no
  `http.client.requests` metric or automatic trace propagation; adding
  `spring-boot-starter-restclient` and building from its `RestClient.Builder` would bring both. Two counters:
  `unstructured_drafts.draft.saves{outcome=created|updated|conflict|rules_failed|invalid}` and
  `unstructured_drafts.hearing_check.removals{kind, operation}`; and
  `unstructured_drafts.court_room.missing` (ADR-005).
- **Audit (NFR-005):** unchanged; `cp-audit-filter-springboot` audits both operations when
  `CP_UD_AUDIT_ENABLED=true`. No new audit code.
- **Security (FR-040, NFR-004):** no change to `ActionRoute.ROUTES`, the Drools rules or
  `PermissionConstants`. Hearing is called as the user, and its response is the access filter: the
  check removes anything the user's hearing response does not contain, and a 409 is only returned
  after hearing admitted the user (ADR-008). No vendor media type on our endpoints; vendor types
  only on outbound `Accept`.
- **Personal data:** draft content holds offence wording and result text (contract legal basis);
  no names, URNs or email addresses are stored (ADR-006); users by ID only.

---

## 18. Testing approach (detail in Stage 4 test specs)

This repo's CLAUDE.md wins over CDKS: **one test source set** (`src/test`, ITs named `*IT`), test
names `{action}_{scenario}_should_{expectation}`, every `@SpringBootTest` imports
`PostgresTestConfiguration`, coverage ratchet 0.90 line and branch (may rise, never fall), PMD and
Checkstyle on tests.

| Level | Classes |
|---|---|
| Unit | `EntityTagsTest`, `AnnouncedTimesTest`, `DraftStructureValidatorTest`, `DraftRulesValidatorTest`, `HearingCheckServiceTest` (most cases of §9), `HearingDtoMapperTest`, `SubmissionStateMapperTest` (the §10 table), `ReasonForUseServiceTest`, `DraftContentMapperTest`, `GlobalExceptionHandlerTest`, `SubmissionServiceTest` (order of checks with mocks) |
| Client (WireMock, no Spring context) | `HearingClientImplTest`, `ReferenceDataClientImplTest`: headers, timeout → 503, 403, 404, 500, unparseable, no retry (`verify(exactly(1), …)`) |
| IT (Spring Boot + Testcontainers + WireMock) | `SubmissionRepositoryIT` (mapping validates, jsonb round trip, first persist stores `row_version` 1, `@Version` conflict, both unique indexes), `GetSubmissionIT`, `SaveDraftIT`, `ConcurrentSaveIT` (two threads, `CountDownLatch`), `RoundTripIT`, `SaveDraftDormantIT` (seeded `SUBMITTED` rows, AC-004, AC-005, AC-020), `StubControllersIT` *(changed)* |
| Smoke | `scripts/container-smoke.sh` *(changed)*: the admitted `getSubmission` check expects `200` |

`StubControllersIT` changes: `GET /submission` → 200 for the CPR and System Users members; `PUT
/submission/draft` with `{"cases":[],"applications":[]}` → 400 (structure rule) for both; other
operations still 501; the 403 cases unchanged.

---

## 19. CDKS alignment and deviations

| Area | CDKS | Here | Why |
|---|---|---|---|
| Layering | thin controllers → services → repo; `@RestControllerAdvice` | same | pattern standard |
| Controllers | implement generated API | same (`SubmissionApi`) | Contract Rule |
| Mappers | MapStruct `componentModel = "spring"` interfaces, default methods where hand mapping is clearer | same | — |
| Entities | Lombok `@Getter @Setter`, `@JdbcTypeCode(NAMED_ENUM)`, `@Embeddable` ids | same; plus `@JdbcTypeCode(SqlTypes.JSON)` for `content` (CDKS has no jsonb) | LLD §2 |
| Clients | `clients/<system>/{Client, ClientImpl, ClientConfig, dto, mapper}`, `CQRSClientProperties`, `CJSCPPUID` header | same | — |
| HTTP stack | Apache HttpClient 5 pool, static `RestClient.builder()`, one `cqrsRestClient` | same: pool, static builder, one `cqrsRestClient` (`cqrs.client.*` timeouts), retries off; no payload debug logging | pattern standard (CRA-497); retries off and no payload logs for NFR-001/ADR-011 |
| Client configuration | `application-clients.yml` imported by `application.yml`; `CdkClientsConfig` + `ExternalClientsConfig` | `application-clients.yml` imported by `application.yaml`; one `ClientsConfig` | fewer classes; one client set |
| DTOs | one record per file in `dto/` | the response subset as nested records of `HearingResponse`, plus `HearingSnapshot` | only what the check and save use (CRA-497) |
| Client bean | `HearingClientImpl` is both `@Component` and `@Bean` | registered once | avoid duplicate beans |
| Error body | own `ErrorResponse` JSON | contract problem models, `application/problem+json` | contract 0.0.3 |
| Tests | `src/test` + `src/integrationTest`; mocked `RestClient`; names like `onValidation_traceIdEqualsAmbientCorrelationId` | single `src/test` with `*IT`; WireMock for clients; `{action}_{scenario}_should_{expectation}` | this repo's CLAUDE.md wins |
| Task manager | `ExecutionService` for ingestion tasks | not used (§14) | scope |
| Correlation | full `correlation/` package with MDC | outbound propagation only | scope; enough for tracing across hearing |
| Env prefix | `CP_CDK_` | `CP_UD_` | platform DevOps rule |

---

## 20. Deployment

- **Helm / infrastructure:** no change (shared `springboot-app` chart; no new port, identity or
  secret). Network policy must already allow egress to the gateway used for usersgroups; hearing
  and reference data are reached through the same `CP_UD_BASE_URL`. Confirm in Stage 3 that the
  policy admits the hearing and reference data query paths.
- **Flux (`cpp-flux-config`):** `UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID` already exists. Only once TC-8 is live, add
  `CP_UD_REASONS_VALIDATION_ENABLED=true` to `apps/base/services/unstructured-drafts-service/` (and stack overlays such as
  `apps/overlays/stacks/ste-29/`) **before** the service PR merges.
- **Pipeline:** unchanged (GitHub Actions → ADO pipeline 460 → ACR).
- **Contract:** no change needed for ADR-004 (0.0.3 already declares 502 on `getSubmission` and
  422 on `saveDraft`). OQ-026 may still ask the contract owner for 0.0.4.
- **Data:** no migration.
- **Rollout:** dev → staging → live as usual. Reason validation on per environment only once TC-8
  is live there.
- **Reversibility:** high. The change fills two stub methods; reverting restores 501. Rows written
  by saves stay valid for any later version of the code (`schemaVersion` 1).

---

## 21. Implementation outline for Stage 3

Order (each step builds on the previous; sub-tickets follow the requirements' candidate split):

1. **Prerequisites (outside this repo):** Flux keys (§15); agreement on the ADRs.
2. **Story 1 — problem details and error mapping:** `GlobalExceptionHandler`,
   `exception/*`, `EntityTags`. Unit tests. (FR-011,
   FR-028, FR-034, FR-038, FR-039.)
3. **Story 2 — persistence:** `domain/*`, `domain/content/*`, `repo/*`, `SubmissionQueryService`,
   `SubmissionWriter`, `DayState`; `SubmissionRepositoryIT`. **Spike first:** which JSON
   `FormatMapper` Hibernate picks under Spring Boot 4 / Jackson 3 (risk 2). (FR-017, FR-037.)
4. **Story 3 — hearing client and check (CRA-497, CRA-498):** `http/*`, `clients/common`,
   `clients/config`, `clients/hearing/**`, `application-clients.yml`, `HearingCheckService`, the
   `hearing-magistrates.json` stub from the SIT sample. (FR-020 to FR-027.)
5. **Story 4 — load:** `SubmissionStateMapper`, `SubmissionService.load`,
   `SubmissionController.getSubmission`; `GetSubmissionIT`; `StubControllersIT` GET case;
   `container-smoke.sh`. (FR-001 to FR-009.)
6. **Story 6 — reason for use:** `clients/referencedata/**`, `ReasonForUseService`, switch, stub.
   (FR-031 to FR-033.) Can run in parallel with step 5.
7. **Story 5 — save:** validators, `AnnouncedTimes`, `SubmissionService.save`,
   `SubmissionController.saveDraft`; `SaveDraftIT`, `ConcurrentSaveIT`, `SaveDraftDormantIT`;
   `StubControllersIT` PUT case. (FR-010 to FR-019, FR-028 to FR-030, FR-035, FR-036.)
8. **Story 7 — round trip and configuration:** `RoundTripIT`, compose and test properties, the
   `docs/api-contract.md` update (operations implemented). (AC-019, NFR-007, NFR-008.)

### Files touched (Stage 3)

| File | Change |
|---|---|
| `controllers/SubmissionController.java` | override `getSubmission`, `saveDraft` |
| `controllers/GlobalExceptionHandler.java`, `exception/*.java` | new |
| `services/*.java`, `services/mapper/*.java` | new (§4) |
| `domain/*.java`, `domain/content/*.java` | new |
| `repo/SubmissionRepository.java`, `repo/SubmissionEmailRepository.java` | new |
| `clients/common/CQRSClientProperties.java`, `clients/config/ClientsConfig.java` | new |
| `clients/hearing/**`, `clients/referencedata/**` | new |
| `http/RestClientFactoryConfig.java`, `http/CorrelationIdInterceptor.java` | new |
| `gradle/libs.versions.toml`, `gradle/dependencies/*.gradle` | add `httpclient5` (ADR-011) |
| `config/TimeConfig.java`, `util/EntityTags.java` | new |
| `src/main/resources/application.yaml`, `src/main/resources/application-clients.yml` | `cqrs.client.*` in the clients file, imported by `application.yaml`; `unstructured-drafts.*`, Jackson strictness (§15) |
| `docker/wiremock/mappings/*.json`, `docker/wiremock/__files/*.json` | hearing and reference data stubs (§16) |
| `docker-compose.yml` | `UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID`, `CP_UD_REASONS_VALIDATION_ENABLED` for `app`; comment on what WireMock now stands in for |
| `src/test/resources/application.properties` | `UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID` for tests |
| `util/EnvironmentUtil.java` | new, as CDKS (`getSystemUserId`) |
| `src/test/java/**` | new unit tests and ITs (§18); `StubControllersIT` changed |
| `scripts/container-smoke.sh` | admitted `getSubmission` expects 200 (CLAUDE.md checklist 4) |
| `docs/api-contract.md` | record the two operations as implemented |
| `gradle/github/test.gradle` | raise the coverage thresholds if the new code allows (never lower) |

Not changed: `ActionRoute.java`, `acl/unstructured-drafts-rules.drl`, `PermissionConstants.java`,
`ApiContractTest.java` (the eight operations do not move), `V1001`, `Dockerfile`. CLAUDE.md is
updated as each story lands.

---

## 22. Risks and trade-offs

1. **Hearing response shape not verified on a real environment** (partly checked: a sample
   response confirms the field locations, cloned offences in `courtOrder.courtOrderOffences`, and
   the sitting-day format; see §6.3) (cloned offences under
   `courtApplicationCases[].offences` vs `courtOrder.courtOrderOffences`, `sittingDay` time zone,
   `{}` for not found, 403 for refusal). A wrong guess removes items the user can see, silently.
   *Mitigation:* the mapper reads both cloned-offence locations; capture one real `hearing.get.hearing`
   response for a breach application on SIT (LLD §10) and turn it into the WireMock body before the
   check story merges; removal counters per kind make surprises visible.
2. **Hibernate JSON mapping under Spring Boot 4 / Jackson 3.** The contract models carry Jackson 2
   annotations and the platform libraries may bring Jackson 2 databind; Hibernate may pick a
   different `FormatMapper` from Spring MVC. *Mitigation:* spike at the start of story 2; content
   records use only annotations both understand; `SubmissionRepositoryIT` asserts a byte-for-byte
   round trip; set `hibernate.type.json_format_mapper` explicitly if needed.
3. **Reasons dataset (TC-8) not live** while merges deploy. *Mitigation:* the switch (ADR-003)
   defaults to off (`false`), and Flux sets it on only where the dataset is live; one log line at
   start-up says reason validation is off.
4. **Load and save differ for a missing hearing** (ADR-004): load 502, save 422. *Mitigation:*
   documented in the ADR; a hearing that disappears is rare.
5. **Spring conditional-request handling on PUT.** If Spring MVC ever compared the request
   `If-Match` with the response `ETag` on a `PUT` it would answer 412. Spring applies this to
   `GET`/`HEAD` only today. *Mitigation:* `SaveDraftIT` asserts `If-Match: "1"` → `200` with
   `ETag: "2"`.
6. **Personal data in logs** via Lombok `toString` or binding messages. *Mitigation:* §12 and §17
   rules, a log-capture assertion in `SaveDraftIT` (AC-030) that no text, name or URN appears.

## 23. Alternatives considered

- **JPQL bulk update with `status = 'DRAFT'` in the `WHERE`** — not chosen (ADR-010): the requester
  preferred JPA `@Version` and one entity write path.
- **Asynchronous save through cp-task-manager** — rejected (ADR-010): the contract needs 200 with
  the state and ETag, or 409/422/403, on the same request.
- **Comparing If-Match before the hearing call** (LLD step order) — rejected (ADR-008): a 409 would
  disclose a user ID and time to someone hearing may refuse.
- **Storing URNs and names in `content`** — rejected (ADR-006): more personal data at rest and stale
  values; the response takes them from the same hearing call anyway.
- **Refusing a save whose tree filtering empties it** — rejected (ADR-006): §4.2 says remove, never
  reject; `NOTHING_TO_SUBMIT` is a submit rule.
- **A `V1002` changing `announced_time` to text** — rejected; the column type is fixed (ADR-001).

## 24. New open questions

- **OQ-025 — What `linkedCaseIds` holds.** The check (§9 step 8) removes an application when a
  linked case is not a selected case of this hearing. If the UI sends a breach application's
  original case (not listed in this hearing) in `linkedCaseIds`, every such application would be
  removed. **Resolved (2026-12-23, requester):** `linkedCaseIds` always holds cases of the same hearing; links to cases outside this hearing are descoped. ADR-006 decision 5 stands as written: a linked case not
  kept in this hearing removes the application.
- **OQ-026 — Missing `cases` / `applications` arrays.** The generated `DraftContent` defaults both to
  `[]`, so their absence cannot be detected and is not a 400 as FR-028 says. Fix in the contract
  generator (`containerDefaultToNull`) or accept missing as empty. — Owner: contract owner · Due:
  0.0.4.

## 25. Follow-ups

- **LLD update (requester):** §2 and §4.2 to say the draft row records the court centre and room
  from the first save, refreshed on every save, and that a hearing with neither cannot be saved
  (ADR-005).
- **C4 model (`cp-c4-architecture`):** add relationships from `unstructured-drafts-service` to
  `hearing-query-api` ("hearing.get.hearing, as the user") and to `referencedata-query-api`
  ("unstructured-draft-reasons, as the system user"), and to its Postgres database if not already
  modelled.
- **ADRs:** recorded in [`../adrs/CRA-422-capture-free-text-results.md`](../adrs/CRA-422-capture-free-text-results.md)
  (ADR-001 to ADR-013), all Accepted by the requester on 2026-12-23.
- **Contract repo:** 0.0.4 only if OQ-026 is fixed there.
- **Reference data team:** TC-8 confirmation of the action, path, media type and field names (§7).
