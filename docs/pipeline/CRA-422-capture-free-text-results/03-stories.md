# Tickets: CRA-422 — Capture free-text results from a hearing (backend: load and save the draft)

> **Stage 3 — User stories** · Service: `service-cp-crime-hearing-results-unstructured-drafts`
> **Jira: [CRA-422](https://hmcts.atlassian.net/browse/CRA-422)** (CPR-02) · Programme: CRA-216
> Branch: `docs/CRA-422-DOCS` · Input: [`00-input-brief.md`](00-input-brief.md) ·
> Requirements: [`01-requirements.md`](01-requirements.md) · Design: [`02-design.md`](02-design.md) ·
> ADRs: [`../adrs/CRA-422-capture-free-text-results.md`](../adrs/CRA-422-capture-free-text-results.md)
> (ADR-001 to ADR-013, **all Accepted** by the requester on 2026-12-23; where an ADR differs from 01 or 02, the ADR wins)
> Test specs: `04-test-specs.md` (written in parallel; each story below says which "Story N" scenarios it expects there)
> Status: **draft, awaiting review in the docs PR.** Each story below has its own Jira sub-task of CRA-422, created
> by the requester on 2026-12-23: [CRA-495](https://hmcts.atlassian.net/browse/CRA-495) (Story 1), [CRA-496](https://hmcts.atlassian.net/browse/CRA-496) (Story 2), [CRA-497](https://hmcts.atlassian.net/browse/CRA-497) (Story 3A), [CRA-498](https://hmcts.atlassian.net/browse/CRA-498) (Story 3B), [CRA-499](https://hmcts.atlassian.net/browse/CRA-499) (Story 4), [CRA-500](https://hmcts.atlassian.net/browse/CRA-500) (Story 6), [CRA-501](https://hmcts.atlassian.net/browse/CRA-501) (Story 5A), [CRA-502](https://hmcts.atlassian.net/browse/CRA-502) (Story 5B), [CRA-503](https://hmcts.atlassian.net/browse/CRA-503) (Story 7).

## How to use this document

- Each `## Story` section is one Jira **Sub-task** of CRA-422. The block "Jira fields" gives the summary line
  (prefixed `CRA-422 |`), type, parent, labels and size. Paste the rest as the description.
- Labels on every ticket: `unstructured-drafts`, `backend`, `claude-generated`, `needs-review`. Do not set
  assignee or sprint.
- AC wording is quoted from `01-requirements.md` (AC IDs kept). Where an ADR changed the meaning, the AC is
  shown **as updated** and the change is marked *(updated: ADR-nnn)*. Criteria with IDs `T-<story>-n` are
  **technical criteria** added here from the ADRs and the design; they are not in 01 and need review.
- "Dormant" (as in 01): reachable only after submit ships; built and tested here against rows seeded directly
  in the database.
- **Rule for the traceability table:** the owning story is the one that *builds* the behaviour. A later story
  may re-verify it end to end; that is listed under "Also verified in".

## Ticket map

Sizes are relative effort for one developer including tests (S about 1 to 2 days, M about 3 to 4 days, L about
5 days or more); the rationale is in each story. They are estimates for the team to confirm in refinement.

| # | Jira | Story | Type | Size | Depends on | Can start |
|---|------|-------|------|------|------------|-----------|
| P | [CRA-422](https://hmcts.atlassian.net/browse/CRA-422) | Capture free-text results from a hearing (parent) | Story | — | — | — |
| 1 | [CRA-495](https://hmcts.atlassian.net/browse/CRA-495) | Problem details and error mapping (incl. 428 for missing `If-Match`) | Sub-task | S | — | **Now** |
| 2 | [CRA-496](https://hmcts.atlassian.net/browse/CRA-496) | Persistence: `submission` entity, jsonb tree, repositories, query service and writer | Sub-task | M | 1 | After 1 (spike can start now) |
| 3A | [CRA-497](https://hmcts.atlassian.net/browse/CRA-497) | Hearing client, snapshot and failure mapping (HttpClient 5, WireMock hearing stubs) | Sub-task | M | 1 | After 1 |
| 3B | [CRA-498](https://hmcts.atlassian.net/browse/CRA-498) | Hearing check (`HearingCheckService`): the LLD 4.2 filter | Sub-task | M | 3A | After 3A (types) |
| 4 | [CRA-499](https://hmcts.atlassian.net/browse/CRA-499) | Load the tab: `getSubmission` | Sub-task | L | 1, 2, 3A, 3B | After 2, 3A, 3B |
| 6 | [CRA-500](https://hmcts.atlassian.net/browse/CRA-500) | Reason for use: reference data client, validation and temporary switch | Sub-task | M | 1 | After 1 (parallel with 2 to 4) |
| 5A | [CRA-501](https://hmcts.atlassian.net/browse/CRA-501) | Save the draft: `saveDraft` (first and later saves) | Sub-task | L | 1, 2, 3A, 3B, 4, 6 | After 4 and 6 |
| 5B | [CRA-502](https://hmcts.atlassian.net/browse/CRA-502) | Save the draft: first save after a submit (dormant) | Sub-task | S | 5A | After 5A |
| 7 | [CRA-503](https://hmcts.atlassian.net/browse/CRA-503) | Round trip, authorisation check across both operations, docs and coverage | Sub-task | S | 4, 5A (5B optional) | After 5A |

The numbering follows the candidate split in 01 and the order in design 21 (Story 6 before Story 5, as the save
needs the reason check). Story 3 of 01 is split into 3A and 3B, and Story 5 into 5A and 5B, so that each PR is
reviewable on its own. Merge order: **1, 2, 3A, 3B, 6, 4, 5A, 5B, 7** (6 can merge any time after 1).

```mermaid
flowchart LR
  S1["1 Problem details<br/>and error mapping"]
  S2["2 Persistence"]
  S3A["3A Hearing client<br/>and snapshot"]
  S3B["3B Hearing check"]
  S4["4 Load: getSubmission"]
  S6["6 Reason for use"]
  S5A["5A Save: saveDraft"]
  S5B["5B Save after submit<br/>(dormant)"]
  S7["7 Round trip, auth,<br/>docs, coverage"]
  S1 --> S2
  S1 --> S3A
  S1 --> S6
  S3A --> S3B
  S2 --> S4
  S3B --> S4
  S4 --> S5A
  S6 --> S5A
  S5A --> S5B
  S5A --> S7
  S4 --> S7
  S5B -.optional.-> S7
```

Critical path: 1 → 3A → 3B → 4 → 5A → 7. Stories 2 and 6 run beside it.

Every story leaves the build green and is deployable on its own: the two operations answer 501 (the generated
stub) until Story 4 (`getSubmission`) and Story 5A (`saveDraft`) override them; earlier stories add code that
nothing calls yet. Two stories change what an environment needs, see "External prerequisites".

---

## P — Parent: CRA-422 Capture free-text results from a hearing (backend)

**Jira:** [CRA-422](https://hmcts.atlassian.net/browse/CRA-422) (CPR-02), programme CRA-216.

**User story**
As a **legal adviser or court associate**,
I want **the Send to admin tab to load and save my free-text results for each offence and application of a
Magistrates' hearing sitting day**,
so that **admin can enter the results without me completing the Excel CPR form**.

**Done when:** sub-tasks 1, 2, 3A, 3B, 4, 5A, 6 and 7 are done (5B is done or deferred with the requester's
agreement), a day loads as `NOT_STARTED`, a save persists the whole tree, a later load returns what was saved
filtered against the hearing as it is now, and `getSubmission` and `saveDraft` are verified on STE/dev.

**Out of scope for the whole ticket (ADR-013, brief):** submit (`submitVersion`), discard
(`discardDraftChanges`, stays 501), version history, send status, email, outbox, cp-task-manager, Service Bus,
change labels and comparison (LLD 4.3), the emergency switch `SUBMISSIONS_DISABLED`, all UI.

---

## Standard Definition of Done (applies to every story)

Each story's own section adds to this list; it never relaxes it.

- [ ] Code reviewed and approved (1 approval, `@hmcts/cp-court-hearing` code owners)
- [ ] Unit tests and `*IT` tests cover every AC of the story (`{action}_{scenario}_should_{expectation}`; every
      `@SpringBootTest` imports `PostgresTestConfiguration`); synthetic data only
- [ ] `./gradlew build` green: compile with `-Werror`, tests, PMD (main and test), Checkstyle, coverage gate
      (thresholds in `gradle/github/test.gradle` are a ratchet: raised if the new code allows, never lowered)
- [ ] No new HIGH or CRITICAL vulnerability (Trivy image scan, dependency scan); new dependencies only through
      `gradle/libs.versions.toml`
- [ ] No result text, offence wording, names, URNs, addresses or email addresses in any log line, exception
      message or problem `detail` (NFR-001); content and name-holding classes override `toString()`
- [ ] Contract Rule kept: generated `SubmissionApi` implemented, never a hand-written signature or model;
      `ActionRoute.ROUTES`, the Drools rules and `PermissionConstants` unchanged
- [ ] British English in docs, comments and log messages; Conventional Commits; `final` parameters and locals in
      main code; Google import order, no wildcard imports
- [ ] `CLAUDE.md` updated **only if** a convention or the documented current state changes (proposed in the PR,
      agreed by the team; Story 7 owns the "Current state" update)
- [ ] Any new `CP_UD_` key is present in `cpp-flux-config` for every environment **before** the PR merges
      (a push to `main` deploys)
- [ ] Deployed to and verified on STE/dev (the story's own check is in its "Verification" line)
- [ ] Jira sub-task updated with test evidence (CI run link, coverage figures) and moved to Done

---

## Story 1 — Problem details and error mapping
**Jira: [CRA-495](https://hmcts.atlassian.net/browse/CRA-495)** (Sub-task of [CRA-422](https://hmcts.atlassian.net/browse/CRA-422))

### Jira fields
- **Summary:** `CRA-422 | Problem details and error mapping (RFC 9457) with the contract's codes`
- **Type:** Sub-task · **Parent:** CRA-422 · **Labels:** `unstructured-drafts`, `backend`, `claude-generated`, `needs-review`
- **Size:** S. One handler class, seven small exception classes and `EntityTags`; mostly unit tests. The one
  design point to prove is that the generated binding of the required `If-Match` header reaches the handler.
- **Depends on:** none. **Blocks:** 2, 3A, 6 (they throw its exceptions), and transitively everything else.

### User story
As a **hearing UI developer**,
I want **every error from the unstructured drafts service to be an RFC 9457 problem with the contract's `code`**,
so that **the UI can tell a stale draft from a missing header or a rule failure and build the right message**.

### Background
The service has no exception handler today. The contract (0.0.3) defines `Problem`, `CodedProblem`,
`ConflictProblem` and `RulesProblem`. Spring answers a missing required header with 400, but the contract
wants 428 `PRECONDITION_REQUIRED` for `If-Match` (FR-011; design 12). This story builds the shared error
vocabulary the other stories throw. No operation changes behaviour except that a request to the existing
`PUT .../submission/draft` stub without `If-Match` now answers 428 (binding happens before the 501 body runs).

### Acceptance criteria
- [ ] **AC-011** (FR-011): Given any state, when the user PUTs without `If-Match`, then the response is `428` with `code` `PRECONDITION_REQUIRED` (not `400`), and no hearing, reference data or database write happens.
- [ ] **AC-047** (FR-038): Given each error in AC-011 to AC-043, then the `Content-Type` is `application/problem+json` and the body has `type`, `title`, `status` and the documented `code`; an unexpected exception gives `500` `INTERNAL_ERROR` with no stack trace or message.
- [ ] **T-1-1** (design 12): The handler maps each exception in the design 12 table to its status, `code` and contract model: 400 `INVALID_REQUEST`, 403 `DEPENDENCY_ACCESS_DENIED`, 409 `DRAFT_CHANGED` (`ConflictProblem`, `updatedBy` and `updatedAt` only when known), 422 `RULES_FAILED` (`RulesProblem` with `errors[]`), 428, 500 `INTERNAL_ERROR`, 502 `DEPENDENCY_FAILED`, 503 `HEARING_UNAVAILABLE` or `DEPENDENCY_UNAVAILABLE` by `Dependency`.
- [ ] **T-1-2** (FR-034, NFR-001): `detail` is fixed text per code; no request value, exception message or stack trace ever appears in a body; 4xx are logged with the code and the exception class name only.
- [ ] **T-1-3** (ADR-008): `EntityTags.parseIfMatch` returns N for `"N"` or `N` (1 to 9 digits), throws `PreconditionRequiredException` for a blank value, and returns "never matches" for `W/"N"`, `*`, lists, letters and more than 9 digits; `format(n)` gives `"n"`.
- [ ] **T-1-4** (FR-039, design 12): Problem bodies omit absent fields (no `null`).
- [ ] **T-1-5** (design 12): Exceptions the design does not list but Spring raises with their own status (for example 404, 405) keep that status as a problem, and the catch-all 500 does not turn them into `INTERNAL_ERROR`. The filters' own 401/403/406/415 responses are unchanged.

### Requirements covered
FR-011 (428 mapping and `EntityTags`), FR-038. Supports (does not own): FR-028, FR-034, FR-039 (verified where
they are built, Stories 4 and 5A).

### ADRs applied
ADR-008 (If-Match parsing, 428), ADR-012 (unknown properties are not an error: no handler branch for them).

### Design sections
2 (pipeline), 4 (exception and `util` classes), 8.3, 12.

### Files touched
`controllers/GlobalExceptionHandler.java`, `exception/{InvalidDraftException,
PreconditionRequiredException, DraftChangedException, RulesFailedException, DependencyAccessDeniedException,
DependencyFailedException, DependencyUnavailableException, Dependency}.java`, `util/EntityTags.java`,
`src/test/java/**` (`GlobalExceptionHandlerTest`, `EntityTagsTest`, `StubControllersIT` PUT case without
`If-Match`).

### Test notes
Expect in `04-test-specs.md` under **Story 1**: handler unit tests per exception (status, `Content-Type`, `code`,
body fields, no stack trace); `EntityTagsTest` table of accepted and refused values; an IT sending `PUT
.../submission/draft` without `If-Match` for the CPR user (1111...) and asserting 428 `PRECONDITION_REQUIRED`
(this proves the generated binding reaches the handler, design risk 5 area), and one with a malformed path
UUID asserting 400. If the generated interface does not bind `If-Match` as required, record it and handle in the
handler test rather than hand-writing a signature.

### Dependencies / blocks
No dependency. Blocks every story that throws a problem.

### Out of scope
- Business rules and where the exceptions are thrown (Stories 3A, 5A, 6).
- Any change to the filters' 401/403/406/415.
- `NOTHING_TO_SUBMIT`, `SUBMISSIONS_DISABLED` and other submit-only codes.

### Verification
On STE/dev: `PUT` without `If-Match` returns 428 `application/problem+json`; the other seven operations still
answer 501.

### Definition of done
Standard DoD, plus:
- [ ] `StubControllersIT` updated for the 428 case; all other stub cases unchanged

---

## Story 2 — Persistence
**Jira: [CRA-496](https://hmcts.atlassian.net/browse/CRA-496)** (Sub-task of [CRA-422](https://hmcts.atlassian.net/browse/CRA-422))

### Jira fields
- **Summary:** `CRA-422 | Persistence: submission entity, jsonb draft tree, repositories, query service and writer`
- **Type:** Sub-task · **Parent:** CRA-422 · **Labels:** `unstructured-drafts`, `backend`, `claude-generated`, `needs-review`
- **Size:** M. Two entities, enums, six content records, two repositories, a read service and a writer, each
  with Testcontainers ITs; plus a **spike** on which JSON `FormatMapper` Hibernate picks under Spring Boot 4 and
  Jackson 3 (design risk 2) and the `persist` against `merge` behaviour with a non-null `@Version` (ADR-010).
- **Depends on:** 1 (`DraftChangedException`). **Blocks:** 4, 5A, 5B.

### User story
As a **service developer**,
I want **the `submission` and `submission_email` tables mapped to JPA entities with a typed draft tree and a
single, version-checked write path**,
so that **load and save can read and write drafts safely, never change a submitted version, and detect a
competing save**.

### Background
`V1001` is on `main` and fixed; `ddl-auto: validate` means the entity must match it exactly. ADR-010 chose JPA
`@Version` on `row_version`: the first save is **persisted** (not merged) with version 1, a later save updates the
managed `DRAFT` entity, and a lost race surfaces as `ObjectOptimisticLockingFailureException` or, for two first
saves, a unique-index violation. No transaction is held across an HTTP call (design 13).

### Acceptance criteria
- [ ] **AC-021** (FR-017): Given any save, then no `SUBMITTED` row's columns change (verified by comparing rows before and after in an IT).
- [ ] **AC-046** (FR-037): Given a saved draft, then `content` is jsonb containing `schemaVersion`, and no column or `content` field holds a user name or email address. *(updated: ADR-006: nor a case URN)*
- [ ] **T-2-1** (design 5.1): `Submission` maps every `V1001` column; the application starts with `ddl-auto: validate`; enums map to `submission_status_enum` and `submission_priority_enum`; `SubmissionEmail` is read only (`@Immutable`) with `SubmissionEmailId(submissionId, submissionVersion)`; no JPA relationship between the tables.
- [ ] **T-2-2** (design 5.2): `content` round-trips byte for byte as jsonb for the records in `domain/content` (cases, defendants, offences, applications, cloned offences, `announcedTime`, `schemaVersion` 1), keeping array order; an unknown field in a stored row is ignored on read; `toString()` of the records prints IDs only.
- [ ] **T-2-3** (ADR-010): A new `Submission` persisted with `rowVersion = 1` is stored with `row_version = 1` (not 0, not merged); an update bumps it by exactly 1.
- [ ] **T-2-4** (ADR-010, FR-012, FR-014): Two writers updating the same draft at the same `row_version`: exactly one succeeds, the other gets `DraftChangedException` (from `ObjectOptimisticLockingFailureException`) with the winner's `updated_by` and `updated_at` read again. Two first saves for one (hearing, day): the second is refused by `ux_sub_one_draft_per_hearing_day` and becomes `DraftChangedException`; any other constraint violation is rethrown.
- [ ] **T-2-5** (FR-017, design 13): The writer loads only a row with `status = DRAFT`; `id`, `submission_id`, `hearing_id`, `hearing_day` and `based_on_id` are never changed by an update; a `SUBMITTED` seeded row is untouched by a writer call for the same day.
- [ ] **T-2-6** (design 5.1): `updated_at` is truncated to microseconds, so the value written equals the value read back.
- [ ] **T-2-7** (design 5.3, 8.1): `SubmissionQueryService.currentState(hearingId, day)` returns a `DayState` (draft row, latest `SUBMITTED` row, its `submission_email` row, `basedOnVersion`) in one read-only transaction and derives `status()` and `currentVersion()` (`0` when no rows).

### Requirements covered
FR-017, FR-037. Supports: FR-012, FR-014, FR-015, FR-016 (the write path; owned and verified end to end in 5A and 5B).

### ADRs applied
ADR-010 (`@Version`, persist not merge, one write transaction, no task manager), ADR-006 (no names or URNs
stored), ADR-001 (`announced_time` typed copy: the entity field exists; the parsing is Story 5A).

### Design sections
5 (all), 13, 22 risk 2.

### Files touched
`domain/{Submission,SubmissionStatus,SubmissionPriority,SubmissionEmail,SubmissionEmailId,EmailStatus,
EmailRoute}.java`, `domain/content/{SubmissionContent,ContentCase,ContentDefendant,ContentOffence,
ContentApplication}.java`, `repo/{SubmissionRepository,SubmissionEmailRepository}.java`,
`services/{SubmissionQueryService,SubmissionWriter,DayState}.java`, `src/test/java/**`
(`SubmissionRepositoryIT`, writer IT, content record tests). No migration. If the JSON spike needs it,
`application.yaml` (`hibernate.type.json_format_mapper`) and `gradle/dependencies/spring-db.gradle`.

### Test notes
Expect under **Story 2**: `SubmissionRepositoryIT` (mapping validates, jsonb round trip, first persist stores
`row_version` 1, `@Version` conflict, both unique indexes, seeded `SUBMITTED` rows untouched, GIN index query not
needed here); writer IT with two threads and a `CountDownLatch` for the race; `DayState` unit tests for status
and current version across NOT_STARTED, DRAFT and SUBMITTED seeds. Seed rows with SQL or the repository, never
through the API. Write the spike result (chosen mapper, any configuration) in the PR description.

### Dependencies / blocks
Needs the exceptions from Story 1. Blocks Stories 4, 5A and 5B. If the spike changes the JSON stack, raise it with
the team before merging.

### Out of scope
- Mapping `announcedTime` to the `TIME` column from user input (Story 5A) and any `AnnouncedTimes` logic.
- Hearing filtering, state assembly, mappers to contract models (Stories 3B, 4).
- Writing `submission_email` or any outbox or task table (never in this ticket).
- Any new Flyway migration.

### Verification
Service starts on STE/dev with `ddl-auto: validate` against the existing schema (Flyway unchanged); stubs still 501.

### Definition of done
Standard DoD, plus:
- [ ] The JSON `FormatMapper` spike outcome and the persist-not-merge proof (`row_version` 1) recorded in the PR
- [ ] Entity Javadoc states "content holds what the user entered; the typed columns are copies" (ADR-001)

---

## Story 3A — Hearing client, snapshot and failure mapping
**Jira: [CRA-497](https://hmcts.atlassian.net/browse/CRA-497)** (Sub-task of [CRA-422](https://hmcts.atlassian.net/browse/CRA-422))

### Jira fields
- **Summary:** `CRA-422 | Hearing client (hearing.get.hearing as the user), HearingSnapshot and failure mapping`
- **Type:** Sub-task · **Parent:** CRA-422 · **Labels:** `unstructured-drafts`, `backend`, `claude-generated`, `needs-review`
- **Size:** M. New HTTP stack exactly as CDKS (Apache HttpClient 5 pool, retries off, one `cqrsRestClient`,
  `application-clients.yml`), the hearing DTO subset (only what the check and the save use), the DTO to snapshot
  mapper (Europe/London days, cloned offence locations), the failure mapping, the hearing WireMock stub built
  from the SIT sample, and client tests.
- **Depends on:** 1 (exceptions). **Blocks:** 3B, 4, 5A.

### User story
As a **service developer**,
I want **one call to `hearing.get.hearing` made as the user, turned into a small `HearingSnapshot`, with every
failure mapped to the contract's error**,
so that **load and save can check a draft against the hearing as it is now, and hearing's own access rules decide
what the user may see**.

### Background
LLD 4.2 and 5: the hearing response is also the user's access filter, so the call carries the caller's
`CJSCPPUID`, has a timeout of about 5 seconds and **no retry**. HttpClient 5 retries idempotent GETs on I/O
errors unless switched off (ADR-011). The sample response (23 Dec 2026) fixed the field locations (design 6.3).
Whether a hearing is "found" and whether a day "sits" are told apart here (ADR-004): the client returns
`Optional.empty()` for not found, so callers never read it as a hearing with nothing in it.

### Acceptance criteria
- [ ] **AC-024** (FR-020): Given a load or a save, then exactly one request is made to the hearing stub, carrying the caller's `CJSCPPUID`, and none is retried after a failure.
- [ ] **T-3A-1** (FR-027, ADR-004): `HearingClient.getHearing(hearingId, userId)` returns `Optional.of(snapshot)` for `200` with a `hearing` object; `Optional.empty()` for `200 {}` (no `hearing`) and for `404`; throws `DependencyAccessDeniedException` for `403`; `DependencyUnavailableException(HEARING)` for a read or connect timeout and connection refused; `DependencyFailedException(HEARING)` for `401`, other `4xx`, `5xx`, an unparseable body and a `hearing` without `id`. Logged at WARN with hearing ID, outcome and HTTP status only, never the body.
- [ ] **T-3A-2** (ADR-011 as amended, NFR-003): one `cqrsRestClient`, as CDKS, with connect 2 s and read 5 s (`cqrs.client.*`, configurable through `CP_UD_CQRS_CONNECTION_TIMEOUT_MS` and `CP_UD_CQRS_READ_TIMEOUT_MS`), settings in `application-clients.yml` imported by `application.yaml`; its `CloseableHttpClient` has automatic retries disabled; built with the static `RestClient.builder()` as CDKS.
- [ ] **T-3A-3** (design 6.1): Request is `GET {base}/hearing-query-api/query/api/rest/hearing/hearings/{hearingId}` with `Accept: application/vnd.hearing.get.hearing+json`, the `CJSCPPUID` header set from the argument and `CPPCLIENTCORRELATIONID` copied (sanitised `[A-Za-z0-9._:-]{1,64}`) only when the inbound request had one; no court-list call.
- [ ] **T-3A-4** (ADR-004, design 6.3): The mapper sets `magistrates` from `jurisdictionType == MAGISTRATES` only (missing or unknown is not Magistrates', ADR-007); `sittingDays` are the **Europe/London** dates of `hearingDays[].sittingDay` where `isCancelled` is not `true` (a sitting at 00:30 BST is that London day); `dayLocation(date)` takes `courtCentreId`/`courtRoomId` from that day's entry, each falling back to `courtCentre.id`/`courtCentre.roomId` (ADR-005), and reports "missing" rather than inventing a value.
- [ ] **T-3A-5** (ADR-006, design 6.3): Cases are keyed by `caseId`; defendants by the case's defendant `id` (not the master defendant ID) with `masterDefendantId` and offence IDs (names and URNs are read from Story 4, which displays them); applications by ID with the subject `masterDefendantId`, `linkedCaseIds` (`courtApplicationCases[].prosecutionCaseId` union `courtOrder.courtOrderOffences[].prosecutionCaseId`) and cloned offence IDs (`courtApplicationCases[].offences[].id` union `courtOrder.courtOrderOffences[].offence.id`).
- [ ] **T-3A-6** (ADR-012, NFR-001): Hearing DTOs read only IDs and the fields of design 6.2 and ignore every other field; no payload is logged at any level; the exceptions thrown carry no cause (a response exception's message can quote the body).
- [ ] **T-3A-7** (design 16): The WireMock stub `hearing-magistrates.json` for H1 is the SIT sample response with personal values (names, dates of birth, addresses, email, arrest summons number, URNs, wording) replaced by synthetic ones, so the ITs run on the real structure, including the same offence ID under a case defendant and as a breach application's cloned offence. The failure answers are stubbed per test in `HearingClientImplTest`; Stories 4 and 5 add the failure stub files their ITs need.

### Requirements covered
FR-020, FR-027 (client side). Supports: FR-025 (names and URNs: Story 4 adds them to the snapshot and the responses),
FR-013 (Magistrates' flag and court centre/room source, used by Story 5A).

### ADRs applied
ADR-004 (outcomes, status mapping, London date), ADR-005 (court centre and room source), ADR-006 (snapshot content),
ADR-007 (`jurisdictionType`), ADR-011 as amended (HttpClient 5, retries off, one `cqrsRestClient`, static builder, as
CDKS), ADR-012 (ignore unknown fields).

### Design sections
4, 6 (all), 15 (hearing keys), 16 (hearing stubs), 17 (logging, metrics), 19 (CDKS deviations), 22 risk 1.

### Files touched
`gradle/libs.versions.toml` and `build.gradle` (add `org.apache.httpcomponents.client5:httpclient5`, version from
the Spring Boot BOM), `http/{RestClientFactoryConfig,CorrelationIdInterceptor}.java`,
`clients/common/CQRSClientProperties.java`, `clients/config/ClientsConfig.java`,
`clients/hearing/{HearingClient,HearingClientImpl,HearingClientConfig}.java`,
`clients/hearing/dto/{HearingResponse,HearingSnapshot}.java`, `clients/hearing/mapper/HearingDtoMapper.java`,
`src/main/resources/application-clients.yml` (new; `cqrs.client.*`, existing `CP_UD_BASE_URL`) and
`application.yaml` (imports it), `docker/wiremock/{mappings,__files}/hearing-magistrates.json`, `src/test/java/**`
(`HearingClientImplTest`, `HearingDtoMapperTest`, `support/HearingFixture`). The Europe/London zone is a constant of
the mapper; `docker-compose.yml` is unchanged (`CP_UD_BASE_URL` already points at WireMock).

### Test notes
Expect under **Story 3A**: `HearingClientImplTest` with a WireMock server and no Spring context (headers, 200,
`{}`, 404, 403, 401/400/500/503, `not json`, a hearing without `id`, timeout, dropped connection, nothing listening,
correlation ID, no body in the logs, and `verify(exactly(1), ...)` to prove no retry); `HearingDtoMapperTest` (the
sample's IDs, London date at 23:30 UTC in BST, cancelled day, cloned offences in either location, defendant `id`
against `masterDefendantId`, day location fallbacks, missing lists and IDs). Per
ADR-004 the status mapping and zone are assumptions to confirm on SIT; the stubs encode them, so a correction is a
stub plus mapper change.

### Dependencies / blocks
Needs Story 1. Blocks 3B (the snapshot type), 4, 5A. The first merge that makes a real outbound call is Story 4;
this story only makes the client available. **Before merge of Story 4:** capture a real `hearing.get.hearing`
response for a breach application on SIT and compare it with the stub (design 22 risk 1).

### Out of scope
- The filter itself (Story 3B), any `getSubmission` or `saveDraft` code, any reference data call or DTO (Story 6).
- Caching hearing data; a court-list call; retries.
- Changing `CP_UD_BASE_URL` or the network policy (check in prerequisites).

### Verification
Service starts on STE/dev with the new beans; a unit/IT-only story otherwise (no endpoint changes).

### Definition of done
Standard DoD, plus:
- [ ] `httpclient5` added once, in `libs.versions.toml`; Dependabot picks it up
- [ ] Client bean registered once (not both `@Component` and `@Bean`, design 4 and 19)

---

## Story 3B — Hearing check
**Jira: [CRA-498](https://hmcts.atlassian.net/browse/CRA-498)** (Sub-task of [CRA-422](https://hmcts.atlassian.net/browse/CRA-422))

### Jira fields
- **Summary:** `CRA-422 | Hearing check: remove anything no longer in the hearing from a draft tree (LLD 4.2)`
- **Type:** Sub-task · **Parent:** CRA-422 · **Labels:** `unstructured-drafts`, `backend`, `claude-generated`, `needs-review`
- **Size:** M. One helper class, `HearingCheckService`: it takes the tree, calls the Story 3A client as the user,
  and applies about twelve rules with many edge cases (cascades, selection, applications, cloned offences, empty
  tree, same ID in two scopes), with removal logging and a counter. Tested with the client mocked, so it is quick
  to test but demands thorough unit coverage.
- **Depends on:** 3A (`HearingSnapshot`), 1. **Blocks:** 4, 5A. OQ-025 resolved: `linkedCaseIds` always from the same hearing.

### User story
As a **service developer**,
I want **one helper that reads the hearing and removes from a draft tree anything the hearing no longer holds,
the same code for load and save**,
so that **a user never sees or stores a case, defendant, offence or application that is not in the hearing, and
a load after a save shows exactly what the save stored**.

### Background
LLD 4.2: anything no longer in the hearing is **removed, never rejected**; the check runs on load (without
writing) and on save. ADR-006 settled the open points: cloned offences are checked by ID, a selected defendant
left with no offences is unselected, a case left with no selected defendant is removed, an empty tree is kept,
the service never adds items, and checks are per scope (the same offence ID can sit under a defendant and as a
cloned offence). Names and URNs are not stored.

### Acceptance criteria
- [ ] **AC-025** (FR-021): Given a request containing defendant D1 on case C1 whose hearing record lists D1 only under a different case, then D1 is removed from C1 (defendants are matched by the case's defendant ID, not by master defendant ID).
- [ ] **AC-026** (FR-021, FR-022): Given offence O9 that hearing no longer lists under its defendant, when saved, then O9 is absent from the stored and returned tree and the save succeeds (`200`).
- [ ] **AC-027** (FR-022): Given case C1 that hearing no longer returns, linked to application A1, when saved, then C1, its defendants and offences, and A1 with its cloned offences are all absent from the stored tree.
- [ ] **AC-028** (FR-021, FR-023): Given application A1 whose subject is master defendant M, where the defendant with `masterDefendantId` M is present but `selected: false`, when saved, then A1 and its cloned offences are removed.
- [ ] **AC-029** (FR-023): Given application A1 linked to cases C1 and C2 where C2 is not in the tree, when saved, then A1 is removed with its offences.
- [ ] **AC-030** (FR-024): Given any removal, then a log line records the removed item's kind and ID with the hearing ID and day, and contains no text, name or URN (log captured in the test).
- [ ] **T-3B-1** (ADR-006 decisions 1 and 5): A cloned offence whose ID is not in the snapshot's cloned offence IDs for its application is removed and the application survives with none; an application stays only when it is in the hearing, its `subjectDefendantId` equals the hearing's subject master defendant ID **and** belongs to a kept selected defendant, and every `linkedCaseIds` entry is a kept case that the hearing links to that application.
- [ ] **T-3B-2** (ADR-006 decisions 2 to 4, 6): A removed case or defendant takes what sits under it and applications are then re-evaluated; a selected defendant left with no offences becomes `selected: false, offences: []`; a case left with no selected defendant is removed with its unselected defendants; a tree empty after filtering is returned empty (not refused).
- [ ] **T-3B-3** (ADR-006 decision 7, ADR-012): The check never adds an item (a hearing offence missing from the tree stays missing) and never treats "no snapshot" as "everything removed" (that case is not reachable: callers answer first).
- [ ] **T-3B-4** (ADR-006 consequences): The same offence ID under a case defendant and as a cloned offence of an application is kept in both places when each scope contains it; there is no tree-wide uniqueness rule.
- [ ] **T-3B-5** (FR-019, design 9): Filtering removes elements and never reorders `cases`, `defendants`, `offences`, `applications` or application `offences`.
- [ ] **T-3B-6** (FR-024, design 9 step 12, 17): One INFO line per removal (`kind`, `itemId`, `reason`, `hearingId`, `hearingDay`, `operation`) and one summary line per request with counts; counter `unstructured_drafts.hearing_check.removals{kind, operation}` incremented. IDs and enum values only.

### Requirements covered
FR-021, FR-022, FR-023, FR-024. Supports: FR-019 (order; owned in Story 7), FR-007 (load use; owned in Story 4).

### ADRs applied
ADR-006 (all eight decisions), ADR-004 (not found never read as empty), ADR-012 (never fill in).

### Design sections
9 (all), 17 (logging and counters), 18 (`HearingCheckServiceTest`).

### Files touched
`services/HearingCheckService.java` (one class: `hearing(hearingId, userId)` → `Optional<HearingSnapshot>`, called
first, then `check(snapshot, hearingDay, content, Operation)` → `Result`; nested `Result`, `Operation` and `Kind`), `domain/content/*` (read only),
`src/test/java/**` (`HearingCheckServiceTest` with the log-capture and counter test, `integration/HearingCheckIT`
against the WireMock stub).

### Test notes
Expect under **Story 3B**: `HearingCheckServiceTest` covering each numbered step of design 9 (two kinds of
"removed defendant", every cascade, application subject on a defendant with different `id` and
`masterDefendantId`, `linkedCaseIds` including an unselected or absent case, cloned offence not in hearing,
selected defendant emptied then case emptied, empty tree, order kept after removals, offence ID in two scopes);
a log-capture test that no text, name or URN appears (build the tree with recognisable fake text and assert
absence). AC-025 to AC-029 read "when saved": here they are proved at the check's level, and Story 5A re-verifies
each through the API (**Also verified in:** 5A).

### Dependencies / blocks
Needs the `HearingSnapshot` of Story 3A. Blocks Stories 4 and 5A. **OQ-025 resolved (2026-12-23):** `linkedCaseIds`
always holds cases of the same hearing; links outside this hearing are descoped, so decision 5 stands as written.

### Out of scope
- The client itself (Story 3A: the check only calls it), mapping to contract models, URNs and names in responses (Story 4), persistence.
- Business rules that refuse a request (Story 5A); the structure rules on the tree as sent (Story 5A).
- Comparing with an earlier version or change labels (LLD 4.3).

### Verification
Unit-level story: no endpoint changes; nothing to check on STE/dev beyond a green deploy.

### Definition of done
Standard DoD, plus:
- [ ] Branch coverage on `HearingCheckService` is complete for every rule (the coverage ratchet applies)

---

## Story 4 — Load the tab: `getSubmission`
**Jira: [CRA-499](https://hmcts.atlassian.net/browse/CRA-499)** (Sub-task of [CRA-422](https://hmcts.atlassian.net/browse/CRA-422))

### Jira fields
- **Summary:** `CRA-422 | Load the tab: getSubmission (NOT_STARTED, DRAFT, rules, filtered against the hearing)`
- **Type:** Sub-task · **Parent:** CRA-422 · **Labels:** `unstructured-drafts`, `backend`, `claude-generated`, `needs-review`
- **Size:** L. First story that changes behaviour: the assembler (design 10 table), three mappers, the load flow,
  controller override, the dormant `SUBMITTED` and `latestVersion` paths against seeded rows, `GetSubmissionIT`,
  `StubControllersIT` and `container-smoke.sh` changes, and the first live outbound call in STE.
- **Depends on:** 1, 2, 3A, 3B. **Blocks:** 5A, 7.

### User story
As a **legal adviser or court associate**,
I want **to open the Send to admin tab and see what state the day is in and what I saved, filtered against the
hearing as it is now**,
so that **I land on the defendant selection, my saved entry or the submission history, and never see items that
have left the hearing**.

### Background
Workflow 1 (LLD 4.1). One `hearing.get.hearing` call as the user, one database read, no reference data call.
A day with nothing saved is `NOT_STARTED` with an empty draft and ETag `"0"`, never 404. The `SUBMITTED` state and
`latestVersion` cannot arise until submit ships (dormant, built and tested against seeded rows). A load never
writes (FR-007). ADR-002 fixes `hasUnsubmittedChanges` and `rules`; ADR-004 fixes the not-found and not-sitting
outcomes.

### Acceptance criteria
- [ ] **AC-001** (FR-001, FR-002): Given no `submission` row for hearing H and day D, when a permitted user calls `GET /hearings/H/D/submission`, then the response is `200`, `ETag: "0"`, `submissionStatus` `NOT_STARTED`, `draft` `{draftVersion 0, hasUnsubmittedChanges false, cases [], applications []}` with no other draft fields, no `submissionId`, no `latestVersion`, `rules` `{true, false, false}`.
- [ ] **AC-002** (FR-002): Given a saved draft for hearing H on day D1, when the user loads H on day D2, or another hearing H2 on D1, then the response is `NOT_STARTED` as AC-001.
- [ ] **AC-003** (FR-003): Given a `DRAFT` row with `row_version` 3, no `based_on_id`, `updated_by` U and `updated_at` T, when loaded, then `ETag: "3"`, `submissionStatus` `DRAFT`, `draftVersion` 3, no `basedOnVersion`, `updatedBy` U, `updatedAt` T, `submissionId` = the row's `submission_id`, and the stored reason, priority, announced time and tree. *(updated: ADR-001: the announced time is the raw string kept in `content`; ADR-006: `caseUrn` and `name` come from the hearing response, not the row)*
- [ ] **AC-004** (FR-004, dormant): Given only `SUBMITTED` rows, the latest being version 2 with `row_version` 6, when loaded, then `submissionStatus` `SUBMITTED`, `draftVersion` 6, `basedOnVersion` 2, `hasUnsubmittedChanges` false, `ETag: "6"`, `rules` `{false, true, false}`.
- [ ] **AC-005** (FR-005, dormant): Given a `DRAFT` row based on version 2 and a `submission_email` row for version 2 with `email_status` `FAILED_TO_SEND` and `failed_at` F, when loaded, then `submissionStatus` `DRAFT`, `basedOnVersion` 2, and `latestVersion` `{version 2, ..., notificationStatus FAILED_TO_SEND, failedAt F}` with no `sentAt`.
- [ ] **AC-006** (FR-005): Given no `SUBMITTED` row, when loaded in any state, then `latestVersion` is absent from the JSON (not `null`).
- [ ] **AC-007** (FR-007): Given a stored draft containing case C2 that hearing no longer returns, when loaded, then C2 (and any application linked to it) is absent from the response, and the stored `content` and `row_version` are unchanged afterwards.
- [ ] **AC-008** (FR-008): Given each state in AC-001, AC-003 and AC-004, then `rules` equals respectively `{true,false,false}`, `{true,false,true}` and `{false,true,false}`. *(updated: ADR-002: when the hearing sits on the day, and for `DRAFT` the tree is not empty and the latest version is not `SENDING`; otherwise per the table in the technical criterion T-4-2)*
- [ ] **AC-009** (FR-009): Given a stored draft for day D and a hearing response with no non-cancelled `hearingDays[]` entry for D, when loaded, then the response is `200` with the stored tree filtered against the hearing and every `rules` flag `false`, and no row is written (ADR-004).
- [ ] **AC-050** (FR-009): Given a stored draft for day D and hearing returns an empty response (`{}`) or 404 for the hearing, when loaded, then the response is `502` with code `DEPENDENCY_FAILED`, the stored tree is not returned, and no row is written (ADR-004).
- [ ] **AC-031** (FR-025): Given a request whose `caseUrn` is `"XX"` and defendant `name` is `"Forged NAME"`, when saved, then the response and a later load show the URN and name hearing returns. *(updated: ADR-006: nothing of the sort is stored; Story 4 proves the load side from a seeded row, whose content holds no URN or name, and the mapper that fills them in; Story 5A proves the save side)*
- [ ] **AC-033** (FR-027): Given hearing answers `403` for the user, then the service answers `403` with `code` `DEPENDENCY_ACCESS_DENIED` and a body containing no hearing data.
- [ ] **AC-034** (FR-027): Given hearing does not answer within the timeout, then `503` `HEARING_UNAVAILABLE` within about 6 s; given hearing answers `500` or an unparseable body, then `502` `DEPENDENCY_FAILED`. No row is written in either case.
- [ ] **AC-048** (FR-039): Given a `NOT_STARTED` response, then the JSON has no `submissionId`, `latestVersion`, `basedOnVersion`, `updatedBy`, `updatedAt` keys at all.
- [ ] **T-4-1** (FR-006, ADR-002): `hasUnsubmittedChanges` is `true` when a `DRAFT` row exists, else `false`.
- [ ] **T-4-2** (ADR-002, design 10): With `daySits` = the hearing has a non-cancelled entry for the day: `NOT_STARTED` gives `canEdit = daySits && magistrates`, `canUpdate = false`, `canSubmit = false`; `DRAFT` (before submit or updating) gives `canEdit = daySits`, `canUpdate = false`, `canSubmit = daySits && tree not empty && latest version not SENDING`; `SUBMITTED` gives `canEdit = false`, `canUpdate = daySits`, `canSubmit = false`. `canSubmit` may be `true` although `submitVersion` answers 501 (documented for the UI team).
- [ ] **T-4-3** (FR-001, FR-020, NFR-002): A load makes exactly one hearing call and one database read (read-only transaction), no reference data call, and writes nothing (row, `content` and `row_version` unchanged).
- [ ] **T-4-4** (FR-019): Array order of the stored tree is kept; filtering removes but never reorders.
- [ ] **T-4-5** (FR-001, Contract Rule): `SubmissionController.getSubmission` overrides the generated `SubmissionApi` method, returns `200` with `ETag: "<draftVersion>"` (strong, quoted); `saveDraft` and the other operations are unchanged.
- [ ] **T-4-6** (ADR-004): On a `NOT_STARTED` day the hearing no longer sits on, load returns `200 NOT_STARTED` with every `rules` flag `false`.

### Requirements covered
FR-001, FR-002, FR-003, FR-004, FR-005, FR-006, FR-007, FR-008, FR-009, FR-025, FR-039.

### ADRs applied
ADR-001 (raw `announcedTime` returned from `content`), ADR-002 (`hasUnsubmittedChanges`, `rules`), ADR-004
(502 for not found on load, day not sitting read only), ADR-006 (filter on load; names and URNs added from
hearing), ADR-007 (`magistrates` for `NOT_STARTED` `canEdit`), ADR-012 (no filling in).

### Design sections
2, 3.1, 3.6, 4 (services and mappers), 8.1, 10, 11, 12, 18, 20.

### Files touched
`controllers/SubmissionController.java` (override `getSubmission`), `services/SubmissionService.java` (`load`),
`services/mapper/SubmissionStateMapper.java` (one MapStruct mapper, as CDKS, in place of the planned assembler and two
mappers), `http/RestClientFactoryConfig.java` and `clients/hearing/HearingClientConfig.java` (PR #16 review: a pool per
client, clients closed on shutdown, hearing settings validated),
`clients/hearing/dto/{HearingResponse,HearingSnapshot}.java` and `clients/hearing/mapper/HearingDtoMapper.java` (add
case URNs and defendant display names, design 6.2 and 6.3, with `toString()` overrides),
`src/test/java/**` (`SubmissionStateMapperTest`, `SubmissionServiceTest`, `ClientsConfigTest`, `GetSubmissionIT`,
`StubControllersIT` changed: `GET /submission` 200 for the CPR and System Users members, 403 cases unchanged,
other operations 501), `scripts/container-smoke.sh` (admitted `getSubmission` expects 200, CLAUDE.md checklist
step 4), `docker-compose.yml` and `docker/wiremock/**` only if the smoke hearing needs a stub change, and
`docs/api-contract.md` (note `getSubmission` implemented; the full update is in Story 7).

### Test notes
Expect under **Story 4**: `SubmissionStateMapperTest` as a table over design 10 (each state, `daySits` on and
off, tree empty, `SENDING`); `GetSubmissionIT` with Testcontainers Postgres and WireMock (NOT_STARTED, another day
and hearing, DRAFT, seeded `SUBMITTED` and `latestVersion` for AC-004 to AC-006, filtered load with no write,
day not sitting, `{}` and 404 to 502, 403, timeout, 500, unparseable, key absence in the JSON, one request to the
hearing stub). Seeded rows hold recognisable fake text to prove it is never logged. **Also verified in:** 5A
(AC-031 save side), 7 (round trip). The dormant tests are marked as such.

### Dependencies / blocks
Needs 1, 2, 3A and 3B. Blocks 5A (the service skeleton, assembler and mappers) and 7. **Deployment note:** merging
makes a deployed environment call hearing through the gateway for the first time; confirm the network policy
admits the hearing query path and that `CP_UD_BASE_URL` reaches it (design 20).

### Out of scope
- `saveDraft` and any write; reason for use; `discardDraftChanges`, `getVersions`, `getVersion`, send status.
- Showing the user's name in "Saved by" (the API returns the user ID only).
- A contract change: ADR-004 stays within 0.0.3.
- Change labels and comparison.

### Verification
On STE/dev: an admitted `GET .../submission` for a real Magistrates' hearing returns `200` `NOT_STARTED` with ETag
`"0"`; an unadmitted user still gets 403; `container-smoke.sh` passes with the new status.

### Definition of done
Standard DoD, plus:
- [ ] `scripts/container-smoke.sh` and `StubControllersIT` expect the real `getSubmission` outcome (CLAUDE.md checklist 2 and 4)
- [ ] The UI team is told that `canSubmit` can be `true` while submit answers 501 (ADR-002 comms, recorded in the ticket)

---

## Story 6 — Reason for use: reference data client, validation and temporary switch
**Jira: [CRA-500](https://hmcts.atlassian.net/browse/CRA-500)** (Sub-task of [CRA-422](https://hmcts.atlassian.net/browse/CRA-422))

> **Placeholder (2026-12-29).** The reasons requirements are not final (sub-reasons may be added), so CRA-500
> delivers a skeleton only: `services/ReasonForUseService.check(reasonForUse)` returns `REASON_REQUIRED`
> (`field: reasonForUse`) for a missing or blank code, accepts any other code, and returns `reasonText` `null`
> (`reason_for_use_text` allows `NULL`); test `ReasonForUseServiceTest`. Done: **AC-038** (at service level).
> **Deferred** until the requirements are agreed: AC-039 to AC-042 and T-6-1 to T-6-8 below (reference data
> client and DTO, system user, `REASON_INVALID`, the exemption, the London "today", the switch
> `CP_UD_REASONS_VALIDATION_ENABLED`, wording, WireMock stubs). No Flux key is needed. The rest of this section is
> the full design, kept for when the story resumes.

### Jira fields
- **Summary:** `CRA-422 | Reason for use: reference data client (system user), REASON_REQUIRED/INVALID and temporary switch`
- **Type:** Sub-task · **Parent:** CRA-422 · **Labels:** `unstructured-drafts`, `backend`, `claude-generated`, `needs-review`
- **Size:** M. One client and DTO, one service with four decision steps, a switch, a start-up log and the
  wording rule, plus WireMock stubs; moderate because the dataset shape is proposed and isolated in one class.
- **Depends on:** 1 (exceptions), 3A (`cqrsRestClient` and HttpClient). **Blocks:** 5A.
  **Merge gate:** none for configuration: `UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID` is already in Flux, and `CP_UD_REASONS_VALIDATION_ENABLED` defaults to `false`, so it needs no Flux key until TC-8 is live.

### User story
As a **legal adviser**,
I want **my draft refused when it has no reason for use, or a reason that is not valid today**,
so that **every saved draft can later be submitted with a reason admin recognises**.

### Background
LLD 4.2 step 5 and 5.1 change 2 (TC-8). The reasons dataset (`unstructured-draft-reasons`) may not be live: the
action, path, media type and field names are proposed. ADR-003 builds against the proposed shape behind one DTO
class and adds the temporary switch `CP_UD_REASONS_VALIDATION_ENABLED` (default `false` in `application.yaml`;
Flux sets `true` once the dataset is live). The call is made **as the system user**, not the caller, never cached.

### Acceptance criteria
- [x] **AC-038** (FR-031): Given no `reasonForUse` (or `""` or whitespace), then `422` with `REASON_REQUIRED` on `field` `reasonForUse`.
- [ ] **AC-039** (FR-032): Given `reasonForUse` `"NOT_A_REASON"`, not in the reference data stub for today, then `422` with `REASON_INVALID`; the reference data call carried the configured system user ID, not the caller's.
- [ ] **AC-040** (FR-032): Given a `DRAFT` row saved with `VOLUME_IN_COURTROOM`, and reference data today no longer returning `VOLUME_IN_COURTROOM`, when the user saves again with `VOLUME_IN_COURTROOM`, then the save succeeds.
- [ ] **AC-041** (FR-032): Given the same draft, when the user saves with a different retired code, then `422` `REASON_INVALID`.
- [ ] **AC-042** (FR-033): Given reference data times out, then `503` `DEPENDENCY_UNAVAILABLE`; given it answers `500`, then `502` `DEPENDENCY_FAILED`; nothing written.
- [ ] **T-6-1** (ADR-003, design 7): `ReasonForUseService.check(code, exemption)` decides in order: blank code gives `REASON_REQUIRED` with no call; code equal to the exemption (the day's `DRAFT` row's `reason_for_use`, or, dormant, the latest version's) is accepted with the stored wording and **no call**; switch off is accepted with wording `NULL` and no call; otherwise one call for today, accepted with `reasonText` when listed, else `REASON_INVALID` (`field: reasonForUse`).
- [ ] **T-6-2** (ADR-003): "Today" is `LocalDate.now(clock.withZone(Europe/London))` at the time of the request (a call at 23:30 UTC in BST asks for the London date); the call is `GET .../unstructured-draft-reasons?date={today}` with `Accept: application/vnd.referencedata.query.unstructured-draft-reasons+json` and `CJSCPPUID` = the system user ID from `UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID` (EnvironmentUtil, as CDKS).
- [ ] **T-6-3** (ADR-003, ADR-011 as amended): The gateway client's timeouts (`cqrsRestClient`, connect 2 s, read 5 s, as CDKS), no retry, no cache; timeout or connection failure gives `DependencyUnavailableException(REFERENCE_DATA)` (`DEPENDENCY_UNAVAILABLE`); any non-200, unparseable body or entry without `reasonCode` gives `DependencyFailedException(REFERENCE_DATA)`; a `403` or `404` is also 502 (our setup is wrong, not the user's access).
- [ ] **T-6-4** (ADR-003): `CP_UD_REASONS_VALIDATION_ENABLED=false` skips `REASON_INVALID` only (`REASON_REQUIRED` still applies); the service logs once at start-up, at WARN, that reason validation is off; the property default is `true`.
- [ ] **T-6-5** (ADR-003, NFR-007): the system user ID is read as CDKS does, by `util/EnvironmentUtil.getSystemUserId(Environment)` from `UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID` (already in Flux), at the point of the reference data call, failing with `IllegalStateException` if missing or not a UUID; it is passed to the client as `userId` and sent as `CJSCPPUID`; tests set it in `src/test/resources/application.properties`; `docker-compose.yml` sets it to the WireMock System Users member `22222222-2222-4222-8222-222222222222`.
- [ ] **T-6-6** (ADR-003): Wording for `reason_for_use_text`: from today's entry when valid; unchanged stored wording under the exemption; `NULL` when the switch is off (returned to the caller of `check`; Story 5A writes it).
- [ ] **T-6-7** (ADR-012, NFR-001): Reference data DTOs ignore unknown fields and no payload or reason wording is logged.
- [ ] **T-6-8** (design 16): `referencedata-unstructured-draft-reasons.json` stub returns the four CRA-485 entries for `CJSCPPUID` `2222...` and 403 for any other caller (priority-5 fallback); retired-reason, timeout and 500 cases are stubbed per test through the `WireMockServer` API.

### Requirements covered
FR-031, FR-032, FR-033. Supports: FR-034 (`REASON_*` errors are collected by Story 5A).

### ADRs applied
ADR-003 (all), ADR-011 (timeouts, no retry), ADR-012 (ignore unknown fields), ADR-013 (dormant exemption path,
tested through the service with a stand-in latest version).

### Design sections
7, 15 (reference data and switch keys), 16, 17, 20 (Flux).

### Files touched
`clients/referencedata/{ReferenceDataClient,ReferenceDataClientImpl,ReferenceDataClientConfig}.java`,
`clients/referencedata/dto/{ReasonsForUseResponse,ReasonForUseEntry}.java`, `services/ReasonForUseService.java`,
`src/main/resources/application-clients.yml` (`cqrs.client.referencedata.*`) and `application.yaml` (`unstructured-drafts.business-zone`,
`unstructured-drafts.reasons-validation-enabled`), `docker/wiremock/mappings/referencedata-*.json` and
`__files`, `docker-compose.yml` (`UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID`, `CP_UD_REASONS_VALIDATION_ENABLED` for `app`),
`src/test/resources/application.properties`, `src/test/java/**` (`ReferenceDataClientImplTest`,
`ReasonForUseServiceTest`).

### Test notes
Expect under **Story 6**: `ReferenceDataClientImplTest` (header carries the system user, date parameter, 200, 403,
404, 500, unparseable, timeout, exactly one request); `ReasonForUseServiceTest` over each step of T-6-1, the
switch, "today" across the UTC and London date boundary, wording rules. AC-038 to AC-042 are proved at the service
level here; **Also verified in:** 5A (through `saveDraft`, with "nothing written" and the 422 combination AC-043).

### Dependencies / blocks
Needs Stories 1 and 3A. Blocks 5A. **Flux:** `UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID` already exists;
`CP_UD_REASONS_VALIDATION_ENABLED` defaults to `false`; set it to `true` in Flux only where
TC-8 is live. Without the dataset (TC-8) this story is built and tested against the stub only.

### Out of scope
- Calling the reference data service from `getSubmission` (no call on load, NFR-002).
- Caching reasons; refreshing reason wording on later saves beyond the rules above (submit freezes it).
- Removing the switch (a later ticket, once TC-8 is live everywhere).
- Writing `reason_for_use_text` (Story 5A) and the 422 assembly (Story 5A).

### Verification
On STE/dev: the service starts with the Flux keys; a start-up WARN appears where the switch is off; nothing else
changes (no endpoint uses the service yet).

### Definition of done
Standard DoD, plus:
- [ ] Flux entries merged in `cpp-flux-config` (base and stack overlays) **before** this PR merges
- [ ] The proposed dataset shape is in one DTO class and a comment links to TC-8

---

## Story 5A — Save the draft: `saveDraft`
**Jira: [CRA-501](https://hmcts.atlassian.net/browse/CRA-501)** (Sub-task of [CRA-422](https://hmcts.atlassian.net/browse/CRA-422))

> **Implemented, minimal (with 5B, branch `feat/CRA-501-502-save-draft`).** `SubmissionController.saveDraft`,
> `SubmissionService.save` (S3 to S12), `DraftStructureValidator`, `DraftRulesValidator`, `AnnouncedTimes`,
> `mapper/DraftContentMapper`, the `unstructured_drafts.court_room.missing` counter. Tests: `SubmissionServiceTest`
> (order of checks, first/later/after-submit writes, court room missing), the validator, time and mapper tests,
> `SaveDraftIT` (AC-010, AC-012, AC-018, AC-020, AC-043, T-5A-3, T-5A-8, T-5A-11, unknown property; a save with
> an application and its cloned offence, If-Match `"0"` when a draft exists, a first save on a Crown Court
> hearing, a day without a court room; null list items and U+0000 in a stored text answer 400) and the
> `StubControllersIT` PUT case (400 for both admitted users). `ConcurrentSaveIT` (AC-014, AC-017, TS-543, TS-544,
> TS-548: two saves held on a barrier before the write, one 200 and one 409). The
> `unstructured_drafts.draft.saves{outcome}` counter (TS-542) and the save-path log-capture test (T-5A-10, TS-801)
> are in `SaveDraftIT`. Reason checks beyond `REASON_REQUIRED` wait for Story 6.

### Jira fields
- **Summary:** `CRA-422 | Save the draft: saveDraft with If-Match, optimistic locking, validation, first and later saves`
- **Type:** Sub-task · **Parent:** CRA-422 · **Labels:** `unstructured-drafts`, `backend`, `claude-generated`, `needs-review`
- **Size:** L. The largest flow: S1 to S13 of design 8.2, two validators, `AnnouncedTimes`, a request mapper,
  court centre and room handling with a metric, the 422 collection, and several concurrency and combination ITs.
  Each part is small; the volume of cases is what makes it L.
- **Depends on:** 1, 2, 3A, 3B, 4, 6. **Blocks:** 5B, 7.

### User story
As a **legal adviser or court associate**,
I want **to save my draft results for a hearing day, with whatever I have entered so far, without sending anything
to admin**,
so that **I can leave the tab and come back to find everything as I left it, and know if someone else changed
it meanwhile**.

### Background
Workflow 2 (LLD 4.2). The UI sends the whole tree with `If-Match`; the first save creates the submission; the
response is the full state with the new ETag. ADR-008 sets the order: binding (428/400), structure rules (400),
**hearing call**, If-Match comparison (409), all business rules together (422), hearing filter, write (409 on a
race). ADR-010: one synchronous flow, JPA `@Version`, first save persisted with version 1, no task manager.
ADR-012: unknown properties dropped, IDs not in the hearing removed, subset saved as sent, names and URNs from
the hearing. ADR-005: court centre and room refreshed on every save; missing means the save is refused (502).

### Acceptance criteria
- [ ] **AC-010** (FR-010, FR-013): Given hearing H is a Magistrates' hearing sitting on D and the day is `NOT_STARTED`, when the user PUTs a valid `DraftContent` with `If-Match: "0"`, then the response is `200`, `ETag: "1"`, `submissionStatus` `DRAFT`, `draftVersion` 1, a new `submissionId`, `updatedBy` = the caller's `CJSCPPUID`, and exactly one `DRAFT` row exists for (H, D) with `row_version` 1 and non-null `court_centre_id` and `court_room_id`. *(updated: ADR-005: the values come from the sitting day's entry, else `hearing.courtCentre`)*
- [ ] **AC-012** (FR-012): Given a `DRAFT` row with `row_version` 4 last saved by U2 at T2, when the user PUTs with `If-Match: "3"`, then the response is `409` `DRAFT_CHANGED` with `updatedBy` U2 and `updatedAt` T2, and the row is unchanged.
- [ ] **AC-013** (FR-012): Given a `DRAFT` row exists, when the user PUTs with `If-Match: "0"`, then the response is `409` `DRAFT_CHANGED`.
- [ ] **AC-014** (FR-012): Given two saves with `If-Match: "4"` are processed concurrently against `row_version` 4, then exactly one succeeds with `ETag: "5"` and the other gets `409` `DRAFT_CHANGED`; the row ends with `row_version` 5.
- [ ] **AC-015** (FR-013): Given hearing H is not a Magistrates' hearing and the day is `NOT_STARTED`, when the user saves, then the response is `422` `RULES_FAILED` with an error `NOT_MAGISTRATES_HEARING`, and no row is inserted. *(updated: ADR-007: Magistrates' means `jurisdictionType == MAGISTRATES`; a missing or unknown value is not Magistrates')*
- [ ] **AC-016** (FR-013, FR-027): Given the day is `NOT_STARTED` and the hearing has no non-cancelled `hearingDays[]` entry for D (or hearing returns an empty response), when the user saves, then the response is `422` with an error `HEARING_DAY_NOT_FOUND`, and no row is inserted. *(updated: ADR-004: also on every later save, not only the first)*
- [ ] **AC-017** (FR-014): Given the day is `NOT_STARTED`, when two first saves with `If-Match: "0"` run concurrently, then one returns `200` with `ETag: "1"` and the other `409` `DRAFT_CHANGED` (no `500`), and exactly one `DRAFT` row exists for (H, D).
- [ ] **AC-018** (FR-015): Given a `DRAFT` row with `row_version` 1, when the user saves a different tree with `If-Match: "1"`, then `ETag: "2"`, the stored `content` equals the new tree (after filtering), and `submission_id` and `id` are unchanged.
- [ ] **AC-022** (FR-018): Given a successful save, then no `submission_email` row is written and no task or outbox message exists.
- [ ] **AC-032** (FR-026): Given an offence `number` `"1A"` and `title` that differ from hearing's, when saved, then they are returned as sent; a request `changeType` or `previousText` is not returned.
- [ ] **AC-035** (FR-028): Given a body that is not JSON, a `priority` of `"LOW"`, or an offence without `number`, or a path with a non-UUID `hearingId` or `hearingDay` `2026-13-01`, then `400` `INVALID_REQUEST`, and no dependency is called. Given a body with an unknown property and otherwise valid, then the property is ignored and the save goes ahead (ADR-012).
- [ ] **AC-036** (FR-029): Given each of: `cases: []` with `applications: []`; a case with only unselected defendants; a selected defendant with `offences: []`; an unselected defendant with one offence, then each is `400` `INVALID_REQUEST`.
- [ ] **AC-037** (FR-030): Given two offence texts of 10,001 characters and one of exactly 10,000, then `422` `RULES_FAILED` with two `TEXT_TOO_LONG` errors whose `field` paths name the two offences; nothing is written. A text of 10,000 characters alone saves. *(updated: ADR-009: counted with `String.length()`)*
- [ ] **AC-043** (FR-034): Given a request with no reason and a 10,001-character text, then one `422` response lists both `REASON_REQUIRED` and `TEXT_TOO_LONG`, and its `detail` contains no request value.
- [ ] **AC-044** (FR-035): Given no `priority`, the save succeeds and a load returns no `priority`; given `URGENT`, it is stored and returned.
- [ ] **AC-045** (FR-036): Given `announcedTime` `"10:45"`, a save and load return `"10:45"`; given `"25:99"`, the save does not fail on the time, and the behaviour on load is the one decided in OQ-001. *(updated: ADR-001: `"10:45"` is also written to `announced_time`; `"25:99"` is kept raw in `content`, returned on load, and `announced_time` is `NULL`; parsing is strict `HH:mm`, a value such as `"9:5"` is not parsed and nothing is trimmed)*
- [ ] **T-5A-1** (FR-010, FR-011): `SubmissionController.saveDraft` overrides the generated method, binds `DraftContent` and `If-Match`, and answers `200` with the full `SubmissionState` (as a load would return it) and `ETag` = the new `draftVersion`; a request without `If-Match` is 428 before any dependency call or write (from Story 1).
- [ ] **T-5A-2** (ADR-008, design 8.2): The order is: binding, structure rules (400), hearing call (403/502/503), If-Match comparison (409), then all 422 rules together (hearing day not sitting or hearing not found, Magistrates' on the first save only, `TEXT_TOO_LONG` per field with index paths into the request as sent, `REASON_REQUIRED`, then the reference data call for `REASON_INVALID`), then the hearing filter, then the write. A stale `If-Match` is a 409 before any rule error and with no reference data call; a 409 is never returned to a user hearing refuses.
- [ ] **T-5A-3** (ADR-004): Hearing found but the day not sitting, and hearing not found (`{}` or 404), are both `422 HEARING_DAY_NOT_FOUND` on save.
- [ ] **T-5A-4** (ADR-005): Court centre and room are read from the sitting day's entry, else `hearing.courtCentre`, and refreshed on **every** save; if either is missing the save is refused with `502 DEPENDENCY_FAILED`, nothing is written, a WARN logs hearing ID and day only, and the counter `unstructured_drafts.court_room.missing` is incremented; both columns stay `NOT NULL` (no `V1002`).
- [ ] **T-5A-5** (ADR-006, ADR-012): The stored tree is the request after the hearing filter; the service never adds items; an empty tree after filtering is stored and the save succeeds; `caseUrn` and `name` are not stored and the response carries the hearing's values; a subset of the hearing's IDs is saved as sent; unknown properties are dropped (Spring default) and extra IDs removed.
- [ ] **T-5A-6** (FR-015): A later save replaces the tree, `priority`, `announced_time`, `reason_for_use` and `reason_for_use_text` whole, increments `row_version` by exactly 1, sets `updated_by` and `updated_at`, and leaves `id`, `submission_id`, `hearing_id`, `hearing_day` and `based_on_id` unchanged.
- [ ] **T-5A-7** (ADR-003): Save writes `reason_for_use_text` as `ReasonForUseService.check` returns it (`NULL` while Story 6 is a placeholder; later today's wording when valid, stored wording under the exemption, `NULL` when the switch is off).
- [ ] **T-5A-8** (ADR-001): `announced_time` holds the parsed value only for strict `HH:mm`, else `NULL`; absent stays absent; `content.announcedTime` is the value exactly as sent (never trimmed or normalised).
- [ ] **T-5A-9** (ADR-013, FR-041): Save does **not** honour `SUBMISSIONS_DISABLED` in this ticket; no `submission_email`, outbox or task row is written; the task manager is not used.
- [ ] **T-5A-10** (NFR-002, ADR-010): One hearing call, at most one reference data call (none under the exemption, a blank reason or the switch off), one write transaction; no HTTP call inside a transaction; a log-capture assertion shows no text, name or URN in any log line (design 22 risk 6, AC-030 on the save path).
- [ ] **T-5A-11** (design 22 risk 5): A `PUT` with `If-Match: "1"` returns `200` with `ETag: "2"` (Spring does not apply conditional-request handling to `PUT`).

### Requirements covered
FR-010, FR-012, FR-013, FR-014, FR-015, FR-018, FR-026, FR-028, FR-029, FR-030, FR-034, FR-035, FR-036, FR-041
(resolved as a deferral by ADR-013, with a test that save ignores the switch).

### ADRs applied
ADR-001, ADR-003 (wording on save, reason check), ADR-004, ADR-005, ADR-006, ADR-007, ADR-008, ADR-009, ADR-010,
ADR-012, ADR-013.

### Design sections
2, 3.2 to 3.5, 4, 5.4, 8.2, 8.3, 11, 12, 13, 17, 18, 20, 22 (risks 5 and 6).

### Files touched
`controllers/SubmissionController.java` (override `saveDraft`), `services/SubmissionService.java` (`save`),
`services/{DraftStructureValidator,DraftRulesValidator,AnnouncedTimes}.java`,
`services/mapper/DraftContentMapper.java` (MapStruct; drops `caseUrn`, `name`, `changeType`, `previousText`),
`src/test/java/**` (`EntityTagsTest` additions, `AnnouncedTimesTest`, `DraftStructureValidatorTest`,
`DraftRulesValidatorTest`, `DraftContentMapperTest`, `SubmissionServiceTest` for the order of checks,
`SaveDraftIT`, `ConcurrentSaveIT`, `StubControllersIT` PUT case: `{"cases":[],"applications":[]}` gives 400 for
both admitted users), `docker/wiremock/**` only if more hearing stubs are needed (court room missing).

### Test notes
Expect under **Story 5A**: unit tests for each validator and the order of checks with mocks (a 409 before a 422;
no reference data call when the hearing answered 403/502/503, when the If-Match is stale, or under the exemption);
`SaveDraftIT` (first save, later save, all ACs above, row assertions on `row_version`, court centre and room,
`content`, `announced_time` for `"10:45"`, `"25:99"`, `"9:5"`, absent; the `PUT` with `If-Match: "1"` check;
unknown property dropped; subset saved as sent; cloned offence and defendant offence with the same ID);
`ConcurrentSaveIT` with two threads and a latch (AC-014, AC-017); log capture; no `submission_email` row. AC-025 to
AC-029 are re-verified through the API, **Also verified in:** 3B (unit), and AC-038 to AC-042, AC-031 against
the stubs.

### Dependencies / blocks
Needs 1, 2, 3A, 3B, 4 (the service skeleton, assembler, mappers) and 6. Blocks 5B and 7. **Merge note:** merging
makes `saveDraft` live; reason validation depends on the Flux switch per environment (Story 6).

### Out of scope
- First save after a submit (Story 5B), discard, submit, version history.
- Any change to `ActionRoute`, the Drools rules or `PermissionConstants` (AC-049 is Story 7).
- Honouring `SUBMISSIONS_DISABLED`; change labels; automatic saving; maximum cases per submission beyond the
  schema's `maxItems`.
- Fixing OQ-026 (missing `cases`/`applications` arrays bind as empty; the structure rule still refuses a body with neither).

### Verification
On STE/dev: save then load a draft on a Magistrates' hearing; a stale `If-Match` returns 409; a missing one 428;
a Crown hearing returns 422 `NOT_MAGISTRATES_HEARING`; the `unstructured_drafts.draft.saves` counter moves.

### Definition of done
Standard DoD, plus:
- [ ] `StubControllersIT` PUT case changed from 501 to the real outcome (CLAUDE.md checklist 2)
- [ ] Counters `unstructured_drafts.draft.saves{outcome}` and `unstructured_drafts.court_room.missing` visible

---

## Story 5B — Save the draft: first save after a submit (dormant)
**Jira: [CRA-502](https://hmcts.atlassian.net/browse/CRA-502)** (Sub-task of [CRA-422](https://hmcts.atlassian.net/browse/CRA-422))

> **Implemented with 5A.** `SubmissionService.save` inserts a new `DRAFT` from the latest version (same
> `submission_id`, `based_on_id` = its `id`, `row_version` + 1) and copies its `reason_for_use_text` when the code
> is unchanged; tested in `SubmissionServiceTest` and `SaveDraftIT` (AC-020, T-5B-3; seeded rows). A save and a
> submit by someone else between the read and the insert leave no `DRAFT` row for the indexes to refuse, so
> `SubmissionWriter.insertDraft` re-reads the latest version after its flush, in the same transaction, and rolls
> back with 409 unless it is still the one the save was based on (none for a first save); ADR-010. Submit needs no
> change for it. Tested in `SubmissionRepositoryIT` with seeded versions.

### Jira fields
- **Summary:** `CRA-422 | Save the draft: first save after a submit starts a new DRAFT from the latest version (dormant)`
- **Type:** Sub-task · **Parent:** CRA-422 · **Labels:** `unstructured-drafts`, `backend`, `claude-generated`, `needs-review`
- **Size:** S. One extra branch in the writer and service on top of 5A, plus a seeded-row IT; no new component.
- **Depends on:** 5A. **Blocks:** nothing (Story 7 may run with or without it).

### User story
As a **legal adviser**,
I want **to change an entry that has already been sent to admin and save it as a new draft**,
so that **the sent version stays unchanged and my edits are kept until I resubmit**.

### Background
LLD 4.2 step 7. Dormant: no `SUBMITTED` row can exist through the API until submit ships, so this path is built
and tested against **seeded** rows (ADR-013, FR-016). It must need no change when submit ships, unless the
architects answer OQ-019 differently. `row_version` goes up (previous + 1) so an ETag never goes back to a value
the UI may hold.

### Acceptance criteria
- [ ] **AC-020** (FR-016, dormant): Given version 2 is the latest `SUBMITTED` row with `row_version` 6 and there is no `DRAFT` row, when the user saves with `If-Match: "6"`, then a new `DRAFT` row exists with the same `submission_id`, `based_on_id` = version 2's `id`, `row_version` 7; the response has `ETag: "7"`, `basedOnVersion` 2; version 2's row is unchanged.
- [ ] **T-5B-1** (ADR-013): From the latest version only `submission_id`, `based_on_id` (its `id`), `row_version + 1`, the reason exemption, and its `reason_for_use_text` when the saved reason equals the version's are copied; the tree, priority and time are the request's, checked as for any save.
- [ ] **T-5B-2** (FR-016, ADR-010): This happens whatever that version's email outcome (`SENDING`, `SENT`, `FAILED_TO_SEND`); the new row is persisted (not merged); a stale `If-Match` (not the latest version's `row_version`) is `409 DRAFT_CHANGED`; two concurrent first saves after a submit give one `200` and one `409` (the one-draft-per-submission index).
- [ ] **T-5B-3** (FR-017): No `SUBMITTED` row changes in the process (columns compared before and after).
- [ ] **T-5B-4** (ADR-002): After the save, load returns `DRAFT` with `basedOnVersion` and `latestVersion`, `canEdit = daySits`, `canUpdate = false`, `canSubmit` per the ADR-002 table.

### Requirements covered
FR-016.

### ADRs applied
ADR-013 (what is copied, dormant tests against seeded rows), ADR-010 (persist with `previous + 1`), ADR-002.

### Design sections
3.2 and 5.4 (second bullet), 8.2 (S6, S11), 13, 18 (`SaveDraftDormantIT`).

### Files touched
`services/SubmissionWriter.java`, `services/SubmissionService.java`, `src/test/java/**` (`SaveDraftDormantIT`).

### Test notes
Expect under **Story 5B**: `SaveDraftDormantIT` with seeded `SUBMITTED` rows and `submission_email` rows in each
status (AC-020, T-5B-1 to T-5B-4), clearly labelled dormant; the dormant half of AC-004 and AC-005 stays in Story 4.

### Dependencies / blocks
Needs 5A. If the team prefers, this story can be deferred to the submit ticket with a note on the epic; the live
behaviour of this ticket does not depend on it.

### Out of scope
- Submit, creating `SUBMITTED` rows through the API, discard (Cancel while updating).
- Copying anything else from the version (OQ-019 asks the architects before the submit ticket).

### Verification
Seeded-row IT only; nothing observable on STE/dev until submit ships.

### Definition of done
Standard DoD, plus:
- [ ] Test names and class Javadoc state the path is dormant and seeded

---

## Story 7 — Round trip, authorisation across both operations, documentation and coverage
**Jira: [CRA-503](https://hmcts.atlassian.net/browse/CRA-503)** (Sub-task of [CRA-422](https://hmcts.atlassian.net/browse/CRA-422))

> **Implemented, minimal (branch `feat/CRA-503-round-trip`).** No main code changes. `RoundTripIT`: load, save,
> load, save, stale save with whole-body equality of save and load answers and their ETags (TS-701 to TS-705,
> AC-019, T-7-1); cases [C3, C2, C1] and offences [O3, O1, O2] kept in the order sent, then the hearing drops C3:
> the load filters it without writing and the next save removes it (AC-023, TS-707); an item not in the hearing
> is in neither answer (TS-706); 403 and 401 on both operations make no hearing call and write nothing, and a
> System Users member runs both (AC-049). Already in place from earlier stories: `StubControllersIT` real
> outcomes (T-7-2) and the container smoke 200 (TS-709). `docs/api-contract.md` notes (T-7-4). Coverage gate
> raised from 0.95 to line 0.99 and branch 0.97 (measured 100% and 98.18%, T-7-3). TS-708 is not
> built: there is no reasons switch (CRA-500 is a placeholder). The `CLAUDE.md` update is proposed in the PR.

### Jira fields
- **Summary:** `CRA-422 | Round trip (load, save, load), authorisation check, contract docs and coverage ratchet`
- **Type:** Sub-task · **Parent:** CRA-422 · **Labels:** `unstructured-drafts`, `backend`, `claude-generated`, `needs-review`
- **Size:** S. Mostly tests and documentation over code already built; the configuration items of 01's Story 7
  moved to the stories that need them (6 and 4).
- **Depends on:** 4, 5A (5B optional). **Blocks:** closing the parent.

### User story
As a **hearing UI developer**,
I want **proof that what I save is what I load, for both operations, with the right access control, and the
documentation to match**,
so that **I can build the entry screen on the contract with confidence and the team can maintain it**.

### Background
Closes the ticket. The round trip is the brief's third requirement: after a save, `getSubmission` returns exactly
the draft that was saved, filtered against the hearing as it is now. `updated_at` is truncated to microseconds
(design 5.1) so the two responses are equal. This story also confirms the existing authorisation for both
operations and brings the repository documentation up to date.

### Acceptance criteria
- [ ] **AC-019** (FR-015, round trip): Given a successful save, when the same user loads the day, then the `draft` (`reasonForUse`, `priority`, `announcedTime`, `cases`, `applications`, `draftVersion`) equals the save response's `draft`, provided the hearing has not changed between the calls.
- [ ] **AC-023** (FR-019): Given a request with cases [C2, C1] and offences [O3, O1, O2], when saved and loaded, then the arrays come back in the order sent; after C2 is removed by filtering, the remaining items keep their relative order.
- [ ] **AC-049** (FR-040): Given WireMock user `3333...` with no permission, when calling either operation, then `403` and the hearing, reference data and database are not touched; given no `CJSCPPUID`, then `401`; given user `2222...` (System Users), the operation runs.
- [ ] **T-7-1** (FR-019, design 3.6): The round trip also holds for `updatedBy`, `updatedAt`, `submissionId`, `rules`, `hasUnsubmittedChanges` (all `true`/`false` per ADR-002) and the ETag (save `"n"`, load `"n"`); and after the hearing changes between the calls (a case removed) the load shows the filtered tree while the stored row is unchanged until the next save.
- [ ] **T-7-2** (NFR-008): `StubControllersIT` has real outcomes for `getSubmission` and `saveDraft`, and the other six operations still answer 501; `ApiContractTest` is unchanged (the eight operations do not move).
- [ ] **T-7-3** (NFR-009): The coverage thresholds in `gradle/github/test.gradle` are raised to the new level if the code allows (never lowered), with the figures in the PR.
- [ ] **T-7-4** (docs): `docs/api-contract.md` records `getSubmission` and `saveDraft` as implemented and notes: the load/save difference for a missing hearing (502 against 422, ADR-004), the temporary reasons switch, and that `canSubmit` can be `true` before submit exists. A proposed update to the `CLAUDE.md` "Current state" paragraph and checklist is put in the PR for agreement, not applied silently.

### Requirements covered
FR-019, FR-040. Supports: NFR-008, NFR-009.

### ADRs applied
ADR-002 (rules in the round trip), ADR-010 (`updated_at` precision, one flow), ADR-004 (documented), ADR-003
(documented switch).

### Design sections
3.6, 5.1, 18, 20, 21 (step 8).

### Files touched
`src/test/java/**` (`RoundTripIT`, an authorisation IT across both operations, `StubControllersIT`),
`docs/api-contract.md`, `gradle/github/test.gradle` (raise only), `docker-compose.yml` (a comment on what
WireMock stands in for, if not already added), `CLAUDE.md` only by proposal in the PR.

### Test notes
Expect under **Story 7**: `RoundTripIT` (save, load, equality of the `draft` block; reorder and removal case for
AC-023 with a hearing stub that drops C2 on the second call; a seeded row changed in the hearing between calls);
an authorisation IT with users `1111...`, `2222...` and `3333...` and no `CJSCPPUID` for both operations,
asserting no calls to the hearing or reference data stubs and no database access for 401/403 (WireMock request
journal). Any scenario in `04-test-specs.md` labelled "Story 7".

### Dependencies / blocks
Needs 4 and 5A. 5B is not required. After this story merges, run the end-to-end check on STE/dev and close the
parent.

### Out of scope
- New behaviour in either operation; submit; the UI.
- Changing `ActionRoute`, the Drools rules or `PermissionConstants`.
- Removing the temporary reasons switch.

### Verification
On STE/dev: save then load the same hearing day and compare; unadmitted users get 403; the parent CRA-422's
"Done when" holds.

### Definition of done
Standard DoD, plus:
- [ ] `docs/api-contract.md` updated; `CLAUDE.md` change proposed and agreed (Current state, checklist item 4)
- [ ] Coverage thresholds raised or the reason they cannot rise stated in the PR

---

## Traceability

Owning story = the story that builds the behaviour. "Also verified in" lists later stories that re-prove it
through an operation. **Every FR-001..FR-041 and every AC-001..AC-050 has exactly one owner; nothing is unowned.**
FR-041 and a few items are owned as *explicit deferrals* (marked).

### Functional requirements

| FR | Owner | Also verified in | Note |
|----|-------|------------------|------|
| FR-001 | 4 | 7 | `getSubmission` override |
| FR-002 | 4 | | NOT_STARTED |
| FR-003 | 4 | 5A | DRAFT |
| FR-004 | 4 | | SUBMITTED (dormant, seeded) |
| FR-005 | 4 | 5B | `latestVersion` (dormant, seeded) |
| FR-006 | 4 | | `hasUnsubmittedChanges` (ADR-002) |
| FR-007 | 4 | | filter without writing |
| FR-008 | 4 | 7 | `rules` (ADR-002) |
| FR-009 | 4 | | day not sitting 200, not found 502 (ADR-004) |
| FR-010 | 5A | 7 | `saveDraft` override |
| FR-011 | 1 | 5A | 428 mapping and `EntityTags` |
| FR-012 | 5A | 2 (writer) | If-Match, `@Version` |
| FR-013 | 5A | | first save, Magistrates', court centre/room |
| FR-014 | 5A | 2 (writer) | concurrent first save |
| FR-015 | 5A | 7 | later save replaces whole |
| FR-016 | 5B | | dormant |
| FR-017 | 2 | 5B | submitted rows never change |
| FR-018 | 5A | | nothing sent |
| FR-019 | 7 | 3B, 4 | display order (also unit-tested in 3B) |
| FR-020 | 3A | 4, 5A | one hearing call, no retry |
| FR-021 | 3B | 5A | item rules |
| FR-022 | 3B | 5A | remove, not reject |
| FR-023 | 3B | 5A | applications follow selection |
| FR-024 | 3B | 5A | removals logged by ID |
| FR-025 | 4 | 5A | URNs and names from hearing |
| FR-026 | 5A | | text fields as sent |
| FR-027 | 3A | 4, 5A | hearing failures (client mapping) |
| FR-028 | 5A | 1 | malformed request 400 (binding mapped in 1) |
| FR-029 | 5A | | tree structure rules |
| FR-030 | 5A | | `TEXT_TOO_LONG` |
| FR-031 | 6 | 5A | `REASON_REQUIRED` |
| FR-032 | 6 | 5A | `REASON_INVALID`, exemption |
| FR-033 | 6 | 5A | reference data failures |
| FR-034 | 5A | 1 | 422 collection; shape mapped in 1 |
| FR-035 | 5A | | priority optional |
| FR-036 | 5A | | announced time (ADR-001) |
| FR-037 | 2 | | storage |
| FR-038 | 1 | all | problem details |
| FR-039 | 4 | 1 | absent not null |
| FR-040 | 7 | 4, 5A | authorisation unchanged |
| FR-041 | 5A | | **deferral** (ADR-013): save does not honour the switch; test asserts it |

### Acceptance criteria

| AC | Owner | AC | Owner | AC | Owner | AC | Owner | AC | Owner |
|----|-------|----|-------|----|-------|----|-------|----|-------|
| AC-001 | 4 | AC-011 | 1 | AC-021 | 2 | AC-031 | 4 | AC-041 | 6 |
| AC-002 | 4 | AC-012 | 5A | AC-022 | 5A | AC-032 | 5A | AC-042 | 6 |
| AC-003 | 4 | AC-013 | 5A | AC-023 | 7 | AC-033 | 4 | AC-043 | 5A |
| AC-004 | 4 | AC-014 | 5A | AC-024 | 3A | AC-034 | 4 | AC-044 | 5A |
| AC-005 | 4 | AC-015 | 5A | AC-025 | 3B | AC-035 | 5A | AC-045 | 5A |
| AC-006 | 4 | AC-016 | 5A | AC-026 | 3B | AC-036 | 5A | AC-046 | 2 |
| AC-007 | 4 | AC-017 | 5A | AC-027 | 3B | AC-037 | 5A | AC-047 | 1 |
| AC-008 | 4 | AC-018 | 5A | AC-028 | 3B | AC-038 | 6 | AC-048 | 4 |
| AC-009 | 4 | AC-019 | 7 | AC-029 | 3B | AC-039 | 6 | AC-049 | 7 |
| AC-010 | 5A | AC-020 | 5B | AC-030 | 3B | AC-040 | 6 | AC-050 | 4 |

Counts: Story 1: 2 (AC-011, AC-047) · Story 2: 2 (AC-021, AC-046) · Story 3A: 1 (AC-024) · Story 3B: 6 (AC-025
to AC-030) · Story 4: 14 (AC-001 to AC-009, AC-050, AC-031, AC-033, AC-034, AC-048) · Story 5A: 16 (AC-010,
AC-012 to AC-018, AC-022, AC-032, AC-035 to AC-037, AC-043 to AC-045) · Story 5B: 1 (AC-020) · Story 6: 5
(AC-038 to AC-042) · Story 7: 3 (AC-019, AC-023, AC-049). Total 50.

**Unowned: none.** Items worth the reviewer's attention:
- AC-011 and AC-035 are both about binding. AC-011 is owned by Story 1 because the generated stub binds `If-Match`
  before its 501 body runs; if the generated method does not bind it as required, ownership moves to 5A.
- AC-043 combines `REASON_REQUIRED` (Story 6) with `TEXT_TOO_LONG` and the 422 assembly (5A), so it sits in 5A.
- AC-025 to AC-029 say "when saved" but the behaviour is built in the pure check (3B); each is re-verified
  through `saveDraft` in 5A.
- AC-033 and AC-034 are owned by Story 4 (first operation that can answer) although the mapping is built in 3A.
- AC-031 is owned by Story 4 (the mapper is built there); the save-side proof is in 5A.
- AC-023 ("saved and loaded") is owned by Story 7; Story 3B unit-tests the order.

### Non-functional requirements

| NFR | Owner | Where met |
|-----|-------|-----------|
| NFR-001 (no text, names, URNs in logs) | all (DoD) | 3B and 5A have log-capture tests; 2 and 3A override `toString()` |
| NFR-002 (calls per request) | 4 (load), 5A (save) | T-4-3, T-5A-10 |
| NFR-003 (timeouts, configurable) | 3A (hearing), 6 (reference data) | T-3A-2, T-6-3 |
| NFR-004 (security: hearing as user, 409 after hearing admits) | 5A | T-5A-2 |
| NFR-005 (audit unchanged) | none (no code) | confirmed unchanged in 7 |
| NFR-006 (data, no migration) | 2 | T-2-1 |
| NFR-007 (configuration keys, Flux before merge) | 6 | T-6-5, prerequisites |
| NFR-008 (testability, `StubControllersIT`, smoke) | 4, 5A, 7 | T-7-2 |
| NFR-009 (quality gates) | all (DoD), 7 raises thresholds | T-7-3 |
| NFR-010 (accessibility) | not applicable | error `code` and `field` serve the UI |

---

## External prerequisites and owners

| # | Prerequisite | Needed by | Owner | Notes |
|---|--------------|-----------|-------|-------|
| X1 | **Flux keys** in `cpp-flux-config` (`apps/base/services/unstructured-drafts-service/` and the stack overlays, for example `apps/overlays/stacks/ste-29/`): `UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID` (already present), `CP_UD_REASONS_VALIDATION_ENABLED=true` only once TC-8 is live in that environment (default `false`; deferred with Story 6, not needed for the placeholder). Optional: `CP_UD_CQRS_CONNECTION_TIMEOUT_MS`, `CP_UD_CQRS_READ_TIMEOUT_MS` (defaults 2000, 5000) | Merge of Story 6 (system user key already present; the reasons switch only when TC-8 is live) | Platform / team | A push to `main` deploys; Flux first. `CP_UD_BASE_URL` already exists |
| X2 | **TC-8 reasons dataset** (`unstructured-draft-reasons`: action, path, media type, field names, four CRA-485 entries) | Turning reason validation on per environment (not for merge) | Reference data team with the team | Until live, the switch stays `false` and the service logs it at start-up |
| X3 | **LLD update for ADR-005**: §2 and §4.2 to say the draft row records the court centre and room from the first save, refreshed each save, and a hearing with neither cannot be saved | Before Story 5A is released to a shared environment (not for merge) | Requester | Follow-up recorded in design 25 |
| X4 | **OQ-025 — resolved 2026-12-23**: `linkedCaseIds` always holds cases of the same hearing; outside cases are descoped | None | Requester | ADR-006 decision 5 stands |
| X5 | **OQ-026**: contract generator defaults `cases`/`applications` to `[]` (a missing array binds as empty) | Not blocking; contract 0.0.4 | Contract owner (`api-cp-crime-hearing-results-unstructured-drafts`) | Raised in the api repo; no change here |
| X6 | **Real `hearing.get.hearing` sample from SIT** for a breach application (cloned offences location, `sittingDay` zone, `{}` for not found, 403 for refusal) turned into the WireMock body | Before Story 4 merges | Team / hearing team | LLD 10 "Data to check on SIT"; ADR-004 notes the assumptions |
| X7 | **Network policy / gateway egress** admits the hearing and reference data query paths from the service (design 20) | Before Story 4 and Story 5A deploy | Platform | Same `CP_UD_BASE_URL` as usersgroups |
| X8 | **UI team informed** that `canSubmit` can be `true` while `submitVersion` answers 501 (ADR-002), and that load and save differ for a missing hearing (502 and 422, ADR-004) | Before Story 4 is used by the UI | Requester | Comms, not code |
| X9 | **OQ-023** (CRA-422 has no AC4) and **OQ-024** (Jira and Confluence not read directly; post the summary to CRA-422 once approved) | Before the sub-tasks are created | PO (OQ-023), requester (OQ-024) | Not design questions |
| X10 | **Jira creation**: the requester creates the sub-tasks from this document, links them to CRA-422, and replaces the `CRA-422-<n>` placeholders | Now | Requester | No Atlassian access in this session |
| X11 | **C4 model** relationships to hearing and reference data query APIs (`cp-c4-architecture`) | Not blocking | Team | Design 25 |

---

## Risks carried into the stories

- **Hearing response shape** (design 22 risk 1): a wrong guess removes items silently. Mitigation: X6 before Story 4;
  removal counters per kind (3B).
- **Hibernate JSON mapping under Spring Boot 4 / Jackson 3** (risk 2): a spike at the start of Story 2.
- **Reasons dataset not live** (risk 3): the switch in Story 6 and X1/X2.
- **Load 502 and save 422 for a missing hearing** (risk 4, ADR-004): accepted; documented in Story 7.
- **Spring 412 on `PUT`** (risk 5): T-5A-11.
- **Personal data in logs** (risk 6): log-capture tests in 3B and 5A; `toString()` overrides.
- **Catch-all handler masking Spring's own statuses** (Story 1, T-1-5): not in the design table; the story must
  keep 404 and 405 as they are.
- **Story 4 makes a live outbound call on merge** and Story 6 changes start-up requirements: both are gated by
  X1 and X7.
