# Requirements: CRA-422 — Capture free-text results from a hearing (backend: load and save the draft)

> **Stage 1 — Requirements** · Service: `service-cp-crime-hearing-results-unstructured-drafts`
> **Jira: [CRA-422](https://hmcts.atlassian.net/browse/CRA-422)** (CPR-02) · Programme: CRA-216
> Branch: `docs/CRA-422-DOCS` · Input: [`00-input-brief.md`](00-input-brief.md)
> Sources: LLD "CRA-CPR Tool Replacement – Low-Level Design" (export of 23 Dec 2026; cited as §n),
> REST contract `api-cp-crime-hearing-results-unstructured-drafts` **0.0.3** (cited by operation and
> schema name), `V1001__submission_and_submission_email.sql`, `docs/api-contract.md`,
> `acl/unstructured-drafts-rules.drl`, `filters/ActionRoute.java`.
> Status: **draft, awaiting review**. Do not start Stage 2 (design) until the open questions marked
> *blocking* are answered or explicitly deferred.

---

## Context

The Send to admin tab lets a Magistrates' legal adviser or court associate type free-text results
against each offence, application and cloned offence of one hearing sitting day. This ticket
delivers the backend for the first two workflows of the LLD: **load the tab** (workflow 1, §4.1,
`getSubmission`) and **save the draft** (workflow 2, §4.2, `saveDraft`), and the round trip
between them: a day with nothing saved loads as `NOT_STARTED` with an empty draft and ETag `"0"`;
a save persists the whole tree; a later load returns what was saved, filtered against the hearing
as it is now.

The service today has the schema (`V1001`), the contract 0.0.3, the routes (`ActionRoute.ROUTES`)
and the Drools rules for both operations, and a stub `SubmissionController` answering 501
(CRA-475). There is no hearing client, no reference data client, no JPA entity, no exception
handler and no WireMock stub for hearing or reference data yet.

Submit (workflow 3), discard (Cancel while updating), version history, send status, email, outbox
and task manager are other tickets. Some behaviour in this document (the `SUBMITTED` state,
`latestVersion`, the first save after a submit) can only arise once submit exists. Those
requirements are kept, because the LLD puts them in workflows 1 and 2, and are marked
**dormant**: built and tested here against rows seeded directly in the database, not reachable
through the API until submit ships.

**Note on source:** the CRA-422 story text is taken from the brief's verbatim appendix. Jira and
Confluence were not read directly in this session (no Atlassian tool access), and no summary has
been posted to the Jira epic; see OQ-024.

---

## Actors

| Actor | Description |
|-------|-------------|
| Legal adviser / court associate | Holds the usersgroups permission "Send results to admin (CPR)" (`{"object":"results to admin (CPR)","action":"Send"}`, `PermissionConstants.accessToUdsPermissions()`). Loads the tab and saves the draft through the hearing UI (§4.9) |
| Admin user | Same permission (no separate view-only permission, §4.9). Reads the tab; no admin-specific behaviour in this ticket |
| System user (System Users group) | Admitted to the CPR operations by the existing rule (service-to-service). Also the identity **this service** uses to call reference data (§4.9, §5) |
| Hearing UI (`cpp-ui-hearing`) | The only caller, through the IDAM gateway, which sets `CJSCPPUID` (§1, §3.1) |
| Hearing service (`hearing.get.hearing`) | Dependency: the hearing as it is now, called **as the user** so its access rules apply (§4.2, §5) |
| Reference data (`unstructured-draft-reasons`) | Dependency: the reasons for use valid on a date, called **as the system user** (§5, §5.1 change 2) |
| usersgroups | Dependency of the existing authorisation filter only; no new call in this ticket |

---

## Functional requirements

Priority: **Must** unless stated. "Dormant" means reachable only after submit ships (see Context).

### A. Load the tab — `getSubmission` (workflow 1)

| ID | Requirement | Source | Priority |
|----|-------------|--------|----------|
| FR-001 | `SubmissionController` overrides the generated `SubmissionApi.getSubmission` for `GET /hearings/{hearingId}/{hearingDay}/submission` and answers `200` with a `SubmissionState` body and an `ETag` header. A hand-written signature or model is not allowed (Contract Rule) | §3.2, §4.1; `getSubmission` | Must |
| FR-002 | **NOT_STARTED.** When no `submission` row exists for (`hearing_id`, `hearing_day`), the response is `submissionStatus` `NOT_STARTED`, `draft` = `{ draftVersion: 0, hasUnsubmittedChanges: false, cases: [], applications: [] }` with no `basedOnVersion`, `updatedBy`, `updatedAt`, `reasonForUse`, `priority` or `announcedTime`; no `submissionId`; no `latestVersion`; `ETag: "0"`. It is never 404. Nothing is carried over from another hearing or another sitting day | §2, §3.3, §4.1; `SubmissionStateNotStarted`, `Draft` | Must |
| FR-003 | **DRAFT.** When a `DRAFT` row exists for the day, `submissionStatus` is `DRAFT` and the `draft` block comes from that row: `draftVersion` = `row_version`; `basedOnVersion` = the `submission_version` of the row named by `based_on_id` (absent when `based_on_id` is null); `updatedBy` = `updated_by`; `updatedAt` = `updated_at`; `reasonForUse`, `priority`, `announcedTime` (see FR-036) and `cases`/`applications` from the row, filtered as FR-007. `submissionId` = `submission_id`. `ETag` = `"<row_version>"` | §2, §3.3; `Draft`, `SubmissionState` | Must |
| FR-004 | **SUBMITTED (dormant).** When no `DRAFT` row exists and at least one `SUBMITTED` row exists, `submissionStatus` is `SUBMITTED` and the `draft` block is built from the latest version (highest `submission_version`): `draftVersion` = that row's `row_version`, `basedOnVersion` = its `submission_version`, `hasUnsubmittedChanges` = `false`, the other fields from that row. `ETag` = `"<row_version>"` of that row | §2, §3.3 ("After a send, until Update and resubmit, there is no draft row"); `Draft`, `SubmissionStateSent` | Must (dormant) |
| FR-005 | **latestVersion (dormant).** Present whenever at least one `SUBMITTED` row exists, whatever the `submissionStatus`; absent otherwise. Fields (`VersionSummary`): `version`, `submittedBy`, `submittedAt`, `reasonForUse`, `reasonForUseText`, `priority` from the latest `SUBMITTED` row; `notificationStatus` = `submission_email.email_status`; `sentAt` when `SENT`, `failedAt` when `FAILED_TO_SEND` | §2, §3.3; `VersionSummary`, `SubmissionState.latestVersion` | Must (dormant) |
| FR-006 | **hasUnsubmittedChanges.** `false` for `NOT_STARTED` and `SUBMITTED`. For `DRAFT` the value follows OQ-002 | §3.3; `Draft.hasUnsubmittedChanges`, `SubmissionStateDraft` | Must |
| FR-007 | **Load filters without writing.** Before the stored tree is returned, it is checked against the hearing (FR-020 to FR-026) and anything no longer in the hearing is **left out of the response**. The stored row is not changed by a load; the next save removes those items for good | §4.1 ("without writing"), §4.2; `getSubmission` description | Must |
| FR-008 | **rules block.** Every state response carries `rules` `{ canEdit, canUpdate, canSubmit }` as the service decides it. Values given by the contract examples: `NOT_STARTED` → `true, false, false`; `DRAFT` before the first submit → `true, false, true`; `SUBMITTED` → `false, true, false`. `DRAFT` with a `basedOnVersion` (updating) is not exemplified; proposed `true, false, true`. The meaning of `canSubmit` before submit exists, and the effect of the send window, are OQ-004 | §3.3 ("rules"), §4.1 (Mode); `Rules`, examples | Must |
| FR-009 | **Hearing day not sitting on load.** When the hearing no longer sits on `{hearingDay}`, load returns 200 with the stored tree filtered against the hearing and every `rules` flag false; when hearing returns an empty response (or 404), load returns 502 `DEPENDENCY_FAILED` (ADR-004). A load never writes | §3.4 (`HEARING_DAY_NOT_FOUND`), §4.2; `getSubmission` (no 422 declared) | Must (OQ-005 resolved by ADR-004) |

### B. Save the draft — `saveDraft` (workflow 2)

| ID | Requirement | Source | Priority |
|----|-------------|--------|----------|
| FR-010 | `SubmissionController` overrides `SubmissionApi.saveDraft` for `PUT /hearings/{hearingId}/{hearingDay}/submission/draft`. Body: `DraftContent` (the whole draft, in display order). Success: `200` with the full `SubmissionState` (as a load immediately afterwards would return it) and `ETag` = the new `draftVersion` | §3.2, §4.2 step 5; `saveDraft` | Must |
| FR-011 | **If-Match required.** A request without `If-Match` is refused with `428` `PRECONDITION_REQUIRED` before any dependency call or write. The contract marks the header `required: true`, so the generated binding must not surface its absence as a `400` | §3.1, §3.4; `IfMatchHeader`, `PreconditionRequired` | Must |
| FR-012 | **Optimistic locking.** `If-Match` (a strong ETag, e.g. `"6"`) is compared with the day's current draft version: the `DRAFT` row's `row_version`; `0` when the day is `NOT_STARTED`; the latest version's `row_version` when the day is `SUBMITTED` (dormant). A mismatch is `409` `DRAFT_CHANGED` (`ConflictProblem`) with `updatedBy` and `updatedAt` of the current draft version when there is one. The write itself is conditional on `status = 'DRAFT'` and the expected `row_version`; if no row matches at write time, the request is `409` `DRAFT_CHANGED`, not a lost update. Parsing of non-numeric, weak or `*` values is OQ-016 | §2 (rules on the tables), §3.1, §4.2 step 2, §8 (Concurrency); `IfMatchHeader`, `ConflictProblem`, `DraftChangedProblem` | Must |
| FR-013 | **First save of a day** (no rows, `If-Match: "0"`). From the hearing response: the hearing is a Magistrates' hearing (else `422` `NOT_MAGISTRATES_HEARING`) and has a non-cancelled `hearingDays[]` entry for `{hearingDay}` (else `422` `HEARING_DAY_NOT_FOUND`). Then one `submission` row is inserted: new `id`, new `submission_id`, `hearing_id`, `hearing_day`, `status` `DRAFT`, `submission_version` null, `based_on_id` null, `row_version` `1`, `content`, `priority`, `announced_time`, `reason_for_use`, `reason_for_use_text` (OQ-013), `court_centre_id` and `court_room_id` (both `NOT NULL` in `V1001`; source is OQ-008), `updated_by` = the caller's `CJSCPPUID`, `updated_at` = now. The Magistrates' check is made on the first save only | §4.2 step 3; `saveDraft` description; `V1001` | Must |
| FR-014 | **Concurrent first save.** When two first saves for the same day race, the partial unique index `ux_sub_one_draft_per_hearing_day` refuses the second insert; the second request gets `409` `DRAFT_CHANGED` (with the winner's `updatedBy`/`updatedAt`), never `500` | §2 (one draft per hearing day), §4.2 step 3; `V1001` | Must |
| FR-015 | **Later saves** (a `DRAFT` row exists, `If-Match` = its `row_version`). The row's tree, `priority`, `announced_time`, `reason_for_use` (and text, OQ-013) are **replaced whole** by the request (after FR-020 to FR-033); `row_version` increments by exactly 1; `updated_by` and `updated_at` are set; `id`, `submission_id`, `hearing_id`, `hearing_day` and `based_on_id` do not change | §3.5 (PUT replaces whole), §4.2 step 5 | Must |
| FR-016 | **First save after a submit (dormant).** When the day is `SUBMITTED` and `If-Match` equals the latest version's `row_version`, a new `DRAFT` row is inserted for the **same** `submission_id`, with `based_on_id` = the latest `SUBMITTED` row's `id` and `row_version` = that row's `row_version` + 1 (the ETag never goes back to a value the UI may hold). This happens whatever that version's email outcome. Concurrent first saves after a submit: as FR-014. The stored tree is the request's, checked as for any save; what "copied from the latest version" adds beyond `based_on_id` and the reason exemption (FR-032) is OQ-019 | §4.2 step 7; `saveDraft` description | Must (dormant) |
| FR-017 | **Submitted rows never change.** No save updates a `SUBMITTED` row: every update is conditional on `status = 'DRAFT'` (V1001 has no trigger; the service enforces it, as §2 says) | §2; `V1001` | Must |
| FR-018 | **Nothing is sent.** A save queues no email, outbox message or task and writes no `submission_email` row | Brief (scope); §4.2; CRA-422 AC6 | Must |
| FR-019 | **Display order.** The order of every array (`cases`, `defendants`, `offences`, `applications`, application `offences`) is kept as sent; filtering removes items but never reorders. No `displayOrder` field is added | §3.3 (Order), §10 (Display by case) | Must |

### C. Checking the draft against the hearing (load and save)

| ID | Requirement | Source | Priority |
|----|-------------|--------|----------|
| FR-020 | **One hearing call.** Each load and each save makes exactly one `hearing.get.hearing` call for the hearing in the path, **as the user** (the request's `CJSCPPUID`), with a timeout of about 5 seconds and **no retry**. No court-list call is made | §4.2, §5, §8 (Performance) | Must |
| FR-021 | **Item rules.** An item is still in the hearing when: **hearing day** — the response has a `hearingDays[]` entry for that date that is not cancelled; **case** — its `caseId` is in `prosecutionCases[]`; **defendant** — its `defendantId` is in that case's `defendants[]` (the defendant's ID on the case, **not** the master defendant ID); **offence** — its `offenceId` is under that defendant; **application** — its `applicationId` is in `courtApplications[]` and its subject defendant and linked cases are still in the hearing **and selected**, the subject being matched to the selected defendants through their `masterDefendantId`. How cloned offences are matched is OQ-010 | §4.2 (Checking the draft); `ResultDefendant.defendantId`, `ResultApplication.subjectDefendantId` | Must |
| FR-022 | **Remove, not reject.** Anything no longer in the hearing is removed, never refused. Removing a case or defendant removes what sits under it and any application linked to it, with its offences; a case left with no defendants is removed. What happens when filtering leaves a case with only unselected defendants, a selected defendant with no offences, or an empty tree is OQ-012 | §4.2 | Must |
| FR-023 | **Applications follow the selection.** An application whose linked cases or subject defendant are not selected in the tree is removed with its cloned offences, even when the application is still in the hearing | §3.3 (Required details), §3.6; `ResultApplication` description; CRA-422 AC10 | Must |
| FR-024 | **Removals logged by ID.** Each removal is logged with IDs only (hearing, sitting day, submission and the removed item's ID and kind), never text, names or URNs | §4.2, §8 (Logging) | Must |
| FR-025 | **URNs and names from hearing.** `caseUrn` and defendant `name` in a request are ignored; the response carries the values from the same hearing response. Whether they are stored in `content` or added on each read is OQ-011 | §4.2 step 4; `ResultCase.caseUrn`, `ResultDefendant.name` (readOnly) | Must |
| FR-026 | **Text fields as sent.** Offence `number`, `title`, `wording` and application `title` are taken as the UI sends them and are not compared with hearing (the service checks IDs, not text). `changeType` and `previousText` in a request are ignored | §3.6; `ResultOffence`, `ResultApplication` | Must |
| FR-027 | **Hearing failures.** Hearing refuses the user → `403` `DEPENDENCY_ACCESS_DENIED`, revealing nothing about the hearing; no answer within the timeout → `503` `HEARING_UNAVAILABLE`; an error or an answer the service cannot use → `502` `DEPENDENCY_FAILED`; an empty response (hearing not found) → `422` `HEARING_DAY_NOT_FOUND` on save, never read as a hearing with nothing in it (load: OQ-005). The mapping of hearing's own status codes (for example 404) is OQ-009 | §3.4, §4.2, §5; `Forbidden`, `DependencyFailed`, `ServiceUnavailable` | Must |

### D. Validation on save

| ID | Requirement | Source | Priority |
|----|-------------|--------|----------|
| FR-028 | **Malformed request → 400 `INVALID_REQUEST`** (`CodedProblem`): body not valid JSON; failing the `DraftContent` schema (missing `cases` or `applications`, wrong type, unknown `priority` value, missing offence `number`/`title`, missing application `title`/`subjectDefendantId`/`linkedCaseIds`/`offences`, over a schema `maxLength`/`maxItems`); `hearingId` not a UUID; `hearingDay` not an ISO date. **An unknown property is dropped, not refused** (ADR-012): what the client sends extra is ignored, as extra IDs are removed (ADR-006) | §3.4, §3.5; `BadRequest`, `DraftContent`, `Result*` | Must |
| FR-029 | **Tree structure rules → 400 `INVALID_REQUEST`**, checked by the service because generated code does not enforce `if`/`then`/`contains`: at least one case or application; each case has at least one selected defendant; a selected defendant has at least one offence; an unselected defendant has none. These are checked on the request **as sent**, before hearing filtering | §3.3 (Structure rules), §3.5; `DraftContent`, `ResultCase`, `ResultDefendant` | Must |
| FR-030 | **Text length → 422 `TEXT_TOO_LONG`.** Any offence, cloned-offence or application `text` over 10,000 characters is refused; one `errors[]` entry per offending field with its path (for example `cases[0].defendants[0].offences[2].text`). The schema bound of 100,000 only guards against malformed requests. How characters are counted is OQ-015 | §3.4, §8 (Limits); `ResultOffence.text`, `ResultApplication.text`, `RuleError.field` | Must |
| FR-031 | **Reason required → 422 `REASON_REQUIRED`** (`field: reasonForUse`) when `reasonForUse` is absent or blank | §3.4, §4.2 step 5; `DraftContent.reasonForUse`, `ReasonRequiredProblem` | Must |
| FR-032 | **Reason valid → 422 `REASON_INVALID`** when the code is not among the reasons reference data returns for today (`GET …/unstructured-draft-reasons?date={today}`), called **as the system user**, not cached in the service. **Exception:** a code equal to the one already saved on the day's `DRAFT` row, or (dormant) to the latest version's when the save starts the draft from it, is accepted even if retired since. Which calendar "today" is (Europe/London) is OQ-014 | §3.4, §4.2 step 5, §5, §5.1 change 2; `DraftContent.reasonForUse`, `RuleError` | Must (deferred: CRA-500 is a placeholder until OQ-003 is settled) |
| FR-033 | **Reference data failures.** No answer in time → `503` `DEPENDENCY_UNAVAILABLE`; an error or an unusable answer → `502` `DEPENDENCY_FAILED`. The dataset may not be live (TC-8): OQ-003 | §3.4, §5; `ServiceUnavailable`, `DependencyFailed` | Must (deferred with FR-032) |
| FR-034 | **All 422 failures together.** A 422 is a `RulesProblem` with `code` `RULES_FAILED` and `errors[]` (`code`, `field` when the rule is about one field, English `message`) listing every business rule that failed in the request. `detail` never echoes request values | §3.1, §3.4; `RulesProblem`, `RuleError`, `Problem.detail` | Must |
| FR-035 | **Priority optional on save.** `priority` may be absent on save (it is required on submit only, `PRIORITY_REQUIRED`); when present it is `URGENT` or `NON_URGENT` and is stored in `priority` | §3.4; `DraftContent.priority`, `SaveDraftRequest` | Must |
| FR-036 | **Announced time kept as entered.** A save does not validate `announcedTime` (checked on submit only); the value entered is returned on the next load. How it is held, given that `announced_time` is `TIME`, is OQ-001 | `DraftContent.announcedTime` ("a save keeps whatever was entered"), `Draft.announcedTime` ("may not yet be a valid time"); `V1001` | Must (*blocked by OQ-001*) |

### E. Persistence, responses and errors (both operations)

| ID | Requirement | Source | Priority |
|----|-------------|--------|----------|
| FR-037 | **Storage.** The tree is stored in `submission.content` (jsonb) with a `schemaVersion`; users by user ID only (`updated_by`); no names or email addresses in any column. No new Flyway migration is expected (any change is `V1002__…` and needs explicit agreement) | §2; `V1001`; CLAUDE.md Database Rules | Must |
| FR-038 | **Problem details.** Every error the service generates is RFC 9457 `application/problem+json` with `code`: `INVALID_REQUEST` 400, `DEPENDENCY_ACCESS_DENIED` 403, `DRAFT_CHANGED` 409, `RULES_FAILED` 422, `PRECONDITION_REQUIRED` 428, `INTERNAL_ERROR` 500, `DEPENDENCY_FAILED` 502, `HEARING_UNAVAILABLE`/`DEPENDENCY_UNAVAILABLE` 503. `401`, `403` (rule refusal), `406` and `415` from the existing filters are unchanged | §3.1, §3.4; `Problem`, `CodedProblem` | Must |
| FR-039 | **Absent, not null.** Fields with no value are left out of responses, not sent as `null` | §3.1; `spring.jackson.default-property-inclusion: non_null` | Must |
| FR-040 | **Authorisation unchanged.** Both operations stay behind the existing routes (`unstructured-drafts.get-submission`, `unstructured-drafts.save-draft`) and Drools rules (CPR permission or System Users). A request without `CJSCPPUID` is `401`; without the permission `403`, before any hearing, reference data or database call | §3.1, §4.9; `ActionRoute.ROUTES`, `unstructured-drafts-rules.drl` | Must |
| FR-041 | **Emergency switch.** Whether save honours the `SUBMISSIONS_DISABLED` switch in this ticket is OQ-018 | §3.4, §8; `ServiceUnavailable` | Could (*OQ-018*) |

---

## CRA-422 acceptance criteria mapped to backend requirements

The story has AC1–AC3 and AC5–AC10. **There is no AC4** in the story as written (numbering skips
from AC3 to AC5); see OQ-023.

| Story AC | Backend responsibility | FRs | UI only |
|----------|------------------------|-----|---------|
| AC1 (M1) Magistrates' only; tab opens on the right screen | State drives the screen: `NOT_STARTED` → defendant selection, `DRAFT` → entry screen with what was saved, `SUBMITTED` → history (dormant). First save refuses a non-Magistrates' hearing | FR-002, FR-003, FR-004, FR-013 | Hiding the tab on a non-Magistrates' hearing (`isCrownCourt`, §4.9); showing Submission history (CPR-06) |
| AC2 (M2) Details from Common Platform, read only, in Enter results order | IDs checked against hearing; items no longer in the hearing left out (load) or removed (save); URNs and names from hearing; array order kept; applications for unselected cases or defendants removed | FR-007, FR-019, FR-021–FR-023, FR-025, FR-026 | Rendering from the hearing store; "every application whatever its type" (the UI builds the tree); offence numbering display |
| AC3 (M3–M5) Own box per offence and application, editable until submit | One `text` per offence, cloned offence and application, stored in the tree; replaced whole on each save; 10,000-character limit | FR-015, FR-030, FR-037 | Copy and paste; the boxes themselves |
| AC4 | Does not exist in the story | — | — |
| AC5 (M52) A later hearing starts a new submission | Keyed by hearing and sitting day; a new hearing or day loads `NOT_STARTED`; nothing carried over | FR-002, FR-013 | Auto-select of a single defendant; "submitting creates version 1" is submit (out of scope) |
| AC6 Saved entry kept and editable | Save keeps selection, text, reason, priority and announced time; load returns them; nothing sent; response gives `updatedBy` and `updatedAt` | FR-003, FR-010, FR-015, FR-018, FR-035, FR-036 | Confirmation banner text and the user's name; button order |
| AC7 Active order breach application and cloned offences | Applications and their cloned offences carried in the tree with their own `text`, checked against hearing | FR-021, FR-023, FR-030 | Display position |
| AC8 Defendant selection after reason for use; at least one defendant | Tree structure rules (400); reason for use required on save (422) | FR-029, FR-031, FR-032 | The selection page, error summary, auto-select |
| AC9 Defendants panel | — | — | UI only |
| AC10 Defendants added or removed at any time | Any save may select or unselect defendants; applications follow the selection; no change labels on save (labels are submit, §4.3, not decided) | FR-015, FR-023, FR-029 | Change defendants page, discard warning; after-submit labels (CPR-06/07) |

---

## Non-functional requirements

| ID | Category | Requirement | Threshold |
|----|----------|-------------|-----------|
| NFR-001 | Logging / data protection | Logs carry IDs, outcomes and reason codes only. Never result text, offence wording, names, URNs, addresses or email addresses — including in exception messages, problem `detail` and debug logging of hearing or reference data payloads (§8, §4.2) | Zero tolerance |
| NFR-002 | Performance | Load: one hearing call plus one database read, no reference data call. Save: one hearing call, at most one reference data call (none when FR-032's exception applies is acceptable), and one database transaction (§8). No caching of hearing or reasons in the service | Per request |
| NFR-003 | Timeouts | Hearing about 5 s, no retry on user calls; reference data a short timeout (value OQ-020). Both configurable | Hearing ≤ 5 s |
| NFR-004 | Security | `CJSCPPUID` on every request; existing Drools rules unchanged; hearing called as the user so its access rules apply; the hearing response is the access filter, so nothing outside the user's access is kept or returned; 403 and 422 reveal nothing about the hearing (§3.4, §4.2, §4.9) | All requests |
| NFR-005 | Audit | Every call is audited by the existing `cp-audit-filter-springboot` (off unless `CP_UD_AUDIT_ENABLED`); no new audit code | No change |
| NFR-006 | Data | No new migration expected; `V1001` is fixed. Users by ID only. `content` may hold personal and special category data (contract: Article 6(1)(e) UK GDPR, Schedule 1 Part 2 DPA 2018, Article 9(2)(f)/(g)) | — |
| NFR-007 | Configuration | New settings (hearing base URL and timeout, reference data base URL and timeout) use `CP_UD_` keys that match `cpp-flux-config`; the system user ID is the platform key `UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID`, already in Flux, read as CDKS reads its own; they must exist in every environment before the change merges to `main` (merge deploys) | Before merge |
| NFR-008 | Testability | Unit tests and `*IT` tests (Testcontainers Postgres 17, `@Import(PostgresTestConfiguration.class)`); new WireMock stubs for hearing and reference data with synthetic data only; `StubControllersIT` cases for both operations change from 501; `scripts/container-smoke.sh` 501 check for `getSubmission` changes to its real status (CLAUDE.md checklist 2 and 4) | Build green |
| NFR-009 | Quality gates | `./gradlew build` (`-Werror`, PMD, Checkstyle, coverage ratchet — thresholds may rise, never fall); CDKS layering, naming, mappers, client and exception-handler conventions | CI green |
| NFR-010 | Accessibility | Not applicable to this backend change; the error `code` and `field` let the UI build the GOV.UK error summary (§3.5) | — |

---

## Acceptance criteria

### Load (FR-001 to FR-009)
- **AC-001** (FR-001, FR-002): Given no `submission` row for hearing H and day D, when a permitted user calls `GET /hearings/H/D/submission`, then the response is `200`, `ETag: "0"`, `submissionStatus` `NOT_STARTED`, `draft` `{draftVersion 0, hasUnsubmittedChanges false, cases [], applications []}` with no other draft fields, no `submissionId`, no `latestVersion`, `rules` `{true, false, false}`.
- **AC-002** (FR-002): Given a saved draft for hearing H on day D1, when the user loads H on day D2, or another hearing H2 on D1, then the response is `NOT_STARTED` as AC-001.
- **AC-003** (FR-003): Given a `DRAFT` row with `row_version` 3, no `based_on_id`, `updated_by` U and `updated_at` T, when loaded, then `ETag: "3"`, `submissionStatus` `DRAFT`, `draftVersion` 3, no `basedOnVersion`, `updatedBy` U, `updatedAt` T, `submissionId` = the row's `submission_id`, and the stored reason, priority, announced time and tree.
- **AC-004** (FR-004, dormant): Given only `SUBMITTED` rows, the latest being version 2 with `row_version` 6, when loaded, then `submissionStatus` `SUBMITTED`, `draftVersion` 6, `basedOnVersion` 2, `hasUnsubmittedChanges` false, `ETag: "6"`, `rules` `{false, true, false}`.
- **AC-005** (FR-005, dormant): Given a `DRAFT` row based on version 2 and a `submission_email` row for version 2 with `email_status` `FAILED_TO_SEND` and `failed_at` F, when loaded, then `submissionStatus` `DRAFT`, `basedOnVersion` 2, and `latestVersion` `{version 2, …, notificationStatus FAILED_TO_SEND, failedAt F}` with no `sentAt`.
- **AC-006** (FR-005): Given no `SUBMITTED` row, when loaded in any state, then `latestVersion` is absent from the JSON (not `null`).
- **AC-007** (FR-007): Given a stored draft containing case C2 that hearing no longer returns, when loaded, then C2 (and any application linked to it) is absent from the response, and the stored `content` and `row_version` are unchanged afterwards.
- **AC-008** (FR-008): Given each state in AC-001, AC-003 and AC-004, then `rules` equals respectively `{true,false,false}`, `{true,false,true}` and `{false,true,false}` (subject to OQ-004).
- **AC-009** (FR-009): Given a stored draft for day D and a hearing response with no non-cancelled `hearingDays[]` entry for D, when loaded, then the response is `200` with the stored tree filtered against the hearing and every `rules` flag `false`, and no row is written (ADR-004).
- **AC-050** (FR-009): Given a stored draft for day D and hearing returns an empty response (`{}`) or 404 for the hearing, when loaded, then the response is `502` with code `DEPENDENCY_FAILED`, the stored tree is not returned, and no row is written (ADR-004).

### Save (FR-010 to FR-019)
- **AC-010** (FR-010, FR-013): Given hearing H is a Magistrates' hearing sitting on D and the day is `NOT_STARTED`, when the user PUTs a valid `DraftContent` with `If-Match: "0"`, then the response is `200`, `ETag: "1"`, `submissionStatus` `DRAFT`, `draftVersion` 1, a new `submissionId`, `updatedBy` = the caller's `CJSCPPUID`, and exactly one `DRAFT` row exists for (H, D) with `row_version` 1 and non-null `court_centre_id` and `court_room_id`.
- **AC-011** (FR-011): Given any state, when the user PUTs without `If-Match`, then the response is `428` with `code` `PRECONDITION_REQUIRED` (not `400`), and no hearing, reference data or database write happens.
- **AC-012** (FR-012): Given a `DRAFT` row with `row_version` 4 last saved by U2 at T2, when the user PUTs with `If-Match: "3"`, then the response is `409` `DRAFT_CHANGED` with `updatedBy` U2 and `updatedAt` T2, and the row is unchanged.
- **AC-013** (FR-012): Given a `DRAFT` row exists, when the user PUTs with `If-Match: "0"`, then the response is `409` `DRAFT_CHANGED`.
- **AC-014** (FR-012): Given two saves with `If-Match: "4"` are processed concurrently against `row_version` 4, then exactly one succeeds with `ETag: "5"` and the other gets `409` `DRAFT_CHANGED`; the row ends with `row_version` 5.
- **AC-015** (FR-013): Given hearing H is not a Magistrates' hearing and the day is `NOT_STARTED`, when the user saves, then the response is `422` `RULES_FAILED` with an error `NOT_MAGISTRATES_HEARING`, and no row is inserted.
- **AC-016** (FR-013, FR-027): Given the day is `NOT_STARTED` and the hearing has no non-cancelled `hearingDays[]` entry for D (or hearing returns an empty response), when the user saves, then the response is `422` with an error `HEARING_DAY_NOT_FOUND`, and no row is inserted.
- **AC-017** (FR-014): Given the day is `NOT_STARTED`, when two first saves with `If-Match: "0"` run concurrently, then one returns `200` with `ETag: "1"` and the other `409` `DRAFT_CHANGED` (no `500`), and exactly one `DRAFT` row exists for (H, D).
- **AC-018** (FR-015): Given a `DRAFT` row with `row_version` 1, when the user saves a different tree with `If-Match: "1"`, then `ETag: "2"`, the stored `content` equals the new tree (after filtering), and `submission_id` and `id` are unchanged.
- **AC-019** (FR-015, round trip): Given a successful save, when the same user loads the day, then the `draft` (`reasonForUse`, `priority`, `announcedTime`, `cases`, `applications`, `draftVersion`) equals the save response's `draft`, provided the hearing has not changed between the calls.
- **AC-020** (FR-016, dormant): Given version 2 is the latest `SUBMITTED` row with `row_version` 6 and there is no `DRAFT` row, when the user saves with `If-Match: "6"`, then a new `DRAFT` row exists with the same `submission_id`, `based_on_id` = version 2's `id`, `row_version` 7; the response has `ETag: "7"`, `basedOnVersion` 2; version 2's row is unchanged.
- **AC-021** (FR-017): Given any save, then no `SUBMITTED` row's columns change (verified by comparing rows before and after in an IT).
- **AC-022** (FR-018): Given a successful save, then no `submission_email` row is written and no task or outbox message exists.
- **AC-023** (FR-019): Given a request with cases [C2, C1] and offences [O3, O1, O2], when saved and loaded, then the arrays come back in the order sent; after C2 is removed by filtering, the remaining items keep their relative order.

### Hearing check (FR-020 to FR-027)
- **AC-024** (FR-020): Given a load or a save, then exactly one request is made to the hearing stub, carrying the caller's `CJSCPPUID`, and none is retried after a failure.
- **AC-025** (FR-021): Given a request containing defendant D1 on case C1 whose hearing record lists D1 only under a different case, then D1 is removed from C1 (defendants are matched by the case's defendant ID, not by master defendant ID).
- **AC-026** (FR-021, FR-022): Given offence O9 that hearing no longer lists under its defendant, when saved, then O9 is absent from the stored and returned tree and the save succeeds (`200`).
- **AC-027** (FR-022): Given case C1 that hearing no longer returns, linked to application A1, when saved, then C1, its defendants and offences, and A1 with its cloned offences are all absent from the stored tree.
- **AC-028** (FR-021, FR-023): Given application A1 whose subject is master defendant M, where the defendant with `masterDefendantId` M is present but `selected: false`, when saved, then A1 and its cloned offences are removed.
- **AC-029** (FR-023): Given application A1 linked to cases C1 and C2 where C2 is not in the tree, when saved, then A1 is removed with its offences.
- **AC-030** (FR-024): Given any removal, then a log line records the removed item's kind and ID with the hearing ID and day, and contains no text, name or URN (log captured in the test).
- **AC-031** (FR-025): Given a request whose `caseUrn` is `"XX"` and defendant `name` is `"Forged NAME"`, when saved, then the response and a later load show the URN and name hearing returns.
- **AC-032** (FR-026): Given an offence `number` `"1A"` and `title` that differ from hearing's, when saved, then they are returned as sent; a request `changeType` or `previousText` is not returned.
- **AC-033** (FR-027): Given hearing answers `403` for the user, then the service answers `403` with `code` `DEPENDENCY_ACCESS_DENIED` and a body containing no hearing data.
- **AC-034** (FR-027): Given hearing does not answer within the timeout, then `503` `HEARING_UNAVAILABLE` within about 6 s; given hearing answers `500` or an unparseable body, then `502` `DEPENDENCY_FAILED`. No row is written in either case.

### Validation (FR-028 to FR-036)
- **AC-035** (FR-028): Given a body that is not JSON, a `priority` of `"LOW"`, or an offence without `number`, or a path with a non-UUID `hearingId` or `hearingDay` `2026-13-01`, then `400` `INVALID_REQUEST`, and no dependency is called. Given a body with an unknown property and otherwise valid, then the property is ignored and the save goes ahead (ADR-012).
- **AC-036** (FR-029): Given each of: `cases: []` with `applications: []`; a case with only unselected defendants; a selected defendant with `offences: []`; an unselected defendant with one offence, then each is `400` `INVALID_REQUEST`.
- **AC-037** (FR-030): Given two offence texts of 10,001 characters and one of exactly 10,000, then `422` `RULES_FAILED` with two `TEXT_TOO_LONG` errors whose `field` paths name the two offences; nothing is written. A text of 10,000 characters alone saves.
- **AC-038** (FR-031): Given no `reasonForUse` (or `""` or whitespace), then `422` with `REASON_REQUIRED` on `field` `reasonForUse`.
- **AC-039** (FR-032): Given `reasonForUse` `"NOT_A_REASON"`, not in the reference data stub for today, then `422` with `REASON_INVALID`; the reference data call carried the configured system user ID, not the caller's.
- **AC-040** (FR-032): Given a `DRAFT` row saved with `VOLUME_IN_COURTROOM`, and reference data today no longer returning `VOLUME_IN_COURTROOM`, when the user saves again with `VOLUME_IN_COURTROOM`, then the save succeeds.
- **AC-041** (FR-032): Given the same draft, when the user saves with a different retired code, then `422` `REASON_INVALID`.
- **AC-042** (FR-033): Given reference data times out, then `503` `DEPENDENCY_UNAVAILABLE`; given it answers `500`, then `502` `DEPENDENCY_FAILED`; nothing written.
- **AC-043** (FR-034): Given a request with no reason and a 10,001-character text, then one `422` response lists both `REASON_REQUIRED` and `TEXT_TOO_LONG`, and its `detail` contains no request value.
- **AC-044** (FR-035): Given no `priority`, the save succeeds and a load returns no `priority`; given `URGENT`, it is stored and returned.
- **AC-045** (FR-036): Given `announcedTime` `"10:45"`, a save and load return `"10:45"`; given `"25:99"`, the save does not fail on the time, and the behaviour on load is the one decided in OQ-001.

### Persistence, errors, authorisation (FR-037 to FR-041)
- **AC-046** (FR-037): Given a saved draft, then `content` is jsonb containing `schemaVersion`, and no column or `content` field holds a user name or email address.
- **AC-047** (FR-038): Given each error in AC-011 to AC-043, then the `Content-Type` is `application/problem+json` and the body has `type`, `title`, `status` and the documented `code`; an unexpected exception gives `500` `INTERNAL_ERROR` with no stack trace or message.
- **AC-048** (FR-039): Given a `NOT_STARTED` response, then the JSON has no `submissionId`, `latestVersion`, `basedOnVersion`, `updatedBy`, `updatedAt` keys at all.
- **AC-049** (FR-040): Given WireMock user `3333…` with no permission, when calling either operation, then `403` and the hearing, reference data and database are not touched; given no `CJSCPPUID`, then `401`; given user `2222…` (System Users), the operation runs.

---

## Constraints

- **Contract 0.0.3 is the source of truth** for paths, payloads and codes; implement the generated
  `SubmissionApi`; contract changes go to the api repo first and are released before use here
  (CLAUDE.md Contract Rule). Any gap found in it (OQ-005, OQ-016) is raised there, not patched here.
- **Data model fixed:** `V1001` is on `main`; `announced_time` is `TIME`, agreed with the
  architects, not to be reopened. Any change is a new `V1002__…` with explicit agreement.
- **CDKS** (`cp-case-document-knowledge-service`) is the pattern for layering, entities, mappers,
  clients, exception handling and tests.
- **No vendor media type** on any endpoint; outbound calls to hearing and reference data may use
  their own vendor media types (for example `application/vnd.referencedata.query.unstructured-draft-reasons+json`, §5.1).
- **Deployment:** a push to `main` deploys; new `CP_UD_` settings must exist in `cpp-flux-config`
  for every environment first. Gradle wrapper only.
- **Legal basis:** personal data under Article 6(1)(e) UK GDPR and Schedule 1 Part 2 DPA 2018;
  special category data under Article 9(2)(f) or 9(2)(g) (contract `info.description`).
- **Not decided upstream, do not build:** change labels, comparison with an earlier version, and
  `NOTHING_TO_SUBMIT` (§4.3).

## Out of scope

- Submit (`submitVersion`, workflow 3), discard (`discardDraftChanges`, Cancel while updating —
  confirmed out by the brief; OQ-006), version history (`getVersions`, `getVersion`), send status,
  email, outbox, cp-task-manager, Service Bus.
- Any UI: the tab, reason for use screen, defendant selection, Defendants panel, banners, the
  user's name in "Saved by".
- Change labels and comparison (§4.3), `previousText`, `changeType`.
- Automatic saving (FE-1), MI (§4.8), maximum cases per submission beyond the schema's `maxItems`
  (§8, to be agreed with the PO).

---

## Candidate story split (for Stage 3)

Indicative only; each needs its own Jira sub-ticket under CRA-422.

1. **Problem details and error mapping** — `GlobalExceptionHandler` for 400/409/422/428/500/502/503
   with the contract's codes; missing `If-Match` → 428. FR-011, FR-028, FR-034, FR-038, FR-039.
2. **Persistence layer** — JPA entities for `submission` and `submission_email` (read side),
   jsonb/enum mapping, repositories, the tree model with `schemaVersion`; no migration. FR-037,
   FR-017.
3. **Hearing client and hearing check** — `hearing.get.hearing` as the user, timeout, failure
   mapping, the filter rules and removal logging; WireMock hearing stubs. FR-020 to FR-027.
4. **Load the tab (`getSubmission`)** — state derivation, ETag, rules, latestVersion (dormant),
   filter without writing; `StubControllersIT` and `container-smoke.sh` updated. FR-001 to FR-009.
5. **Save the draft (`saveDraft`)** — If-Match, optimistic locking, first save (Magistrates' and
   day check), later saves, concurrent first save, structure rules, text length, URNs and names,
   announced time per OQ-001, first save after submit (dormant). FR-010 to FR-019, FR-028 to
   FR-030, FR-035, FR-036.
6. **Reason for use** — reference data client as the system user, `REASON_REQUIRED` /
   `REASON_INVALID` with the already-saved exception, 502/503; WireMock stub of the proposed
   dataset. FR-031 to FR-033.
7. **Round trip and configuration** — end-to-end IT (load → save → load), `CP_UD_` settings and
   their Flux entries. AC-019, NFR-007, NFR-008.

---

## Traceability

| FR | LLD | Contract | Story AC | Candidate story |
|----|-----|----------|----------|-----------------|
| FR-001–FR-003 | §2, §3.3, §4.1 | `getSubmission`, `SubmissionState`, `Draft` | AC1, AC5, AC6 | 4 |
| FR-004–FR-005 | §2, §3.3 | `VersionSummary` | AC1 | 4 (dormant) |
| FR-006, FR-008 | §3.3, §4.1 | `Draft`, `Rules` | AC1 | 4 |
| FR-007, FR-009 | §3.4, §4.1, §4.2 | `getSubmission` | AC2 | 3, 4 |
| FR-010–FR-015 | §2, §3.1, §3.5, §4.2 | `saveDraft`, `IfMatchHeader`, `ConflictProblem` | AC1, AC3, AC6 | 1, 5 |
| FR-016–FR-019 | §2, §3.3, §4.2 | `saveDraft` | AC2, AC6, AC10 | 5 |
| FR-020–FR-027 | §3.4, §4.2, §5 | `Result*`, `Forbidden`, `DependencyFailed` | AC2, AC7, AC10 | 3 |
| FR-028–FR-030 | §3.3, §3.4, §3.5, §8 | `DraftContent`, `Result*`, `RuleError` | AC3, AC7, AC8 | 1, 5 |
| FR-031–FR-033 | §3.4, §4.2, §5, §5.1 | `ReasonForUse`, `RulesProblem` | AC8 | 6 |
| FR-034–FR-036 | §3.1, §3.4 | `RulesProblem`, `DraftContent` | AC6 | 1, 5 |
| FR-037–FR-041 | §2, §3.1, §3.4, §4.9, §8 | `Problem`, `CodedProblem` | — | 1, 2, 7 |

---

## Open questions

Blocking = must be answered (or explicitly deferred with a default) before Stage 2.

**Status, 2026-12-23:** every blocking question below was settled with the requester through the ADRs in
[`../adrs/CRA-422-capture-free-text-results.md`](../adrs/CRA-422-capture-free-text-results.md)
(ADR-001 to ADR-013, Accepted). Where an ADR differs from a recommendation here, the ADR wins.

- **OQ-001 (blocking) — Announced time that is not a valid time.** The contract says a save
  "keeps whatever was entered" and the load may return a value that "may not yet be a valid
  time" (`DraftContent.announcedTime`, `Draft.announcedTime`; string, `maxLength` 5). The column
  `announced_time` is `TIME` (fixed). A value such as `"25:99"` or `"9:5"` cannot be stored there.
  Options:
  (a) store the raw string in `content` (the tree) and write `announced_time` only when the value
  parses as `HH:mm`, otherwise `NULL`; the response returns the raw string from `content` —
  honours the contract and the column, no migration, the column stays a typed copy for submit/MI;
  (b) refuse on save with `422` `ANNOUNCED_TIME_INVALID` — contradicts the contract (the code is
  not in `saveDraft`'s 422 list) and AC6;
  (c) store `NULL` and drop the value silently — loses user input, contradicts AC6;
  (d) a `V1002` text column — reopens an agreed decision.
  **Recommendation: (a).** Submit (later ticket) then validates the raw value and writes the
  column. — Owner: team / architects · Due: before Stage 2.
- **OQ-002 (blocking) — `hasUnsubmittedChanges` before any submit.** Defined as "whether the draft
  differs from the last submitted version". Before any submit there is no such version; the
  contract example `SubmissionStateDraft` (first save) shows `true`. For an updating draft
  (dormant), computing a difference needs the comparison §4.3 says not to build. Recommendation:
  `true` whenever a `DRAFT` row exists, `false` otherwise; revisit when §4.3 is decided. — Owner:
  team / PO · Due: before Stage 2.
- **OQ-003 (blocking) — Reasons dataset may not be live (TC-8).** *Reopened 2026-12-29: the reasons
  requirements are not final (sub-reasons may be collected), so CRA-500 is a placeholder that checks
  `REASON_REQUIRED` only; FR-032 and FR-033 wait for the agreed requirements.* Action name, path, media type,
  field names and code format are proposed, not confirmed (§5.1). Without the dataset every save
  fails with 502/503. Options: (a) build against the proposed shape with a WireMock stub of the
  four CRA-485 entries, client behind an interface, and do not deploy reason validation until
  TC-8 closes; (b) the same plus a configuration switch that, while off, accepts any non-blank
  code (REASON_REQUIRED still applies) — not in the LLD; (c) wait for TC-8. Recommendation: (a),
  and decide (b) with the team if TC-8 is not closed before the first deploy. — Owner: team with
  reference data team · Due: before Stage 2.
- **OQ-004 — `rules` before submit exists, and during the send window.** `canSubmit` is `true` for
  a `DRAFT` in the contract example, but submit answers 501 until it ships. Options: compute as
  designed (`true` for `DRAFT`) so the UI and submit need no change later; or `false` until submit
  ships. Recommendation: compute as designed. Also undefined: whether `canUpdate` / `canSubmit` are
  `false` while the latest version is `SENDING` (`SEND_IN_PROGRESS`), and the values for an
  updating draft and a read-only day (OQ-005). — Owner: team / UI · Due: Stage 2.
- **OQ-005 (blocking) — Hearing day not found on load.** LLD §4.2 says an empty hearing response
  fails load, save and submit with `422` `HEARING_DAY_NOT_FOUND`. LLD §3.4 says "on load, a saved
  entry for that day is returned read only", and `getSubmission` declares **no 422** and says the
  same. Two cases must be told apart: (i) hearing found but no non-cancelled `hearingDays[]` entry
  for the day (day moved or removed); (ii) empty response (hearing not found). Recommendation:
  (i) `200` with the stored tree filtered against the hearing, all `rules` `false`; (i) on a
  `NOT_STARTED` day, `200` `NOT_STARTED` with all `rules` `false`; (ii) `422`
  `HEARING_DAY_NOT_FOUND` per §4.2, raised as a contract change (0.0.4) to add 422 to
  `getSubmission` — returning the unfiltered stored tree when the hearing gives nothing would
  bypass hearing's access filtering. — Owner: architects / contract owner · Due: before Stage 2.
  **Resolved by ADR-004 (2026-12-23):** load answers 502 `DEPENDENCY_FAILED`, save 422; no contract change.
- **OQ-006 — Discard in this ticket?** The brief puts `discardDraftChanges` out of scope; it is
  only reachable when an updating draft exists, which needs submit. Confirm it stays out and its
  501 stays. — Owner: team · Due: Stage 3.
- **OQ-007 — Magistrates' check: which hearing field?** The LLD says the first save "confirms the
  hearing is Magistrates'" but not from which field of `hearing.get.hearing` (for example the
  court centre's or hearing's jurisdiction type). Youth and boxwork hearings are PO #8 and #9.
  — Owner: team / hearing team · Due: Stage 2.
- **OQ-008 (blocking) — `court_centre_id` and `court_room_id` on a draft.** Both are `NOT NULL`
  in `V1001`, so the first save must set them, but the LLD only says submit records "courthouse
  and room" (§4.3 step 9). Which hearing fields (hearing level or the sitting day's), what if the
  hearing has no room allocated, and are they refreshed on every save? — Owner: architects · Due:
  before Stage 2.
- **OQ-009 — Hearing response shapes.** Exact endpoint and media type of `hearing.get.hearing`,
  what it returns for a hearing that does not exist (an empty object, `404`?) and for a refused
  user (`403`?), and how `hearingDays[].sittingDay` (an instant) maps to the ISO `{hearingDay}`
  (UTC or Europe/London date). Needed for FR-027 and the WireMock stubs. — Owner: team / hearing
  team · Due: Stage 2.
- **OQ-010 — Cloned offences.** §4.2 checks the application ID, its subject and linked cases, but
  not each cloned offence's ID. Should a cloned offence that is no longer under the application in
  hearing be removed, and where in the hearing response do cloned offences sit? — Owner:
  architects · Due: Stage 2.
- **OQ-011 — Names and URNs in stored `content`.** Should the draft row store `caseUrn` and `name`
  (taken from hearing at save) or leave them out and add them from the hearing response on every
  load? Versions store them "as sent" (`getVersion`); for a draft, adding them at read keeps them
  current and stores less personal data. Recommendation: do not store them in a draft; add on
  read. — Owner: team · Due: Stage 2.
- **OQ-012 — Tree left invalid by filtering.** After removal (FR-022), a case may have only
  unselected defendants, a selected defendant no offences, or the tree may be empty. The LLD
  removes "a case left with no defendants" and fails only on `HEARING_DAY_NOT_FOUND` (and on
  submit `NOTHING_TO_SUBMIT`). Proposed: remove a case left with no selected defendant; unselect a
  selected defendant left with no offences; accept an empty tree on save and store it. — Owner:
  architects · Due: Stage 2.
- **OQ-013 — `reason_for_use_text` on save.** §2 says the service sets the wording from reference
  data and freezes it on submit. Should save write it (valid reason: from today's list; retired
  but already-saved reason: keep the stored wording)? Or should only submit write it? — Owner:
  team · Due: Stage 2.
- **OQ-014 — Which "today".** "Valid today" for `?date=` — the London calendar date at the time
  of the request, or `{hearingDay}`? The LLD says today; confirm Europe/London. — Owner: team ·
  Due: Stage 2.
- **OQ-015 — Counting 10,000 characters.** Java `String.length()` (UTF-16 code units, as the
  GOV.UK character count in the browser) or Unicode code points? They differ for emoji and some
  scripts. Recommendation: match the UI's count. — Owner: team / UI · Due: Stage 2.
- **OQ-016 — If-Match details.** The generated binding marks `If-Match` required (risk of `400`
  instead of `428`). Also: are weak (`W/"6"`), unquoted (`6`), `*` and non-numeric values a `409`
  or a `400`? And on a `NOT_STARTED` day with `If-Match: "3"`, `409` `DRAFT_CHANGED` has no
  `updatedBy`/`updatedAt` to give. Recommendation: accept quoted and unquoted digits, `409` for
  anything else that is not the current version. — Owner: team · Due: Stage 2.
- **OQ-017 — Order of checks and which 422s combine.** LLD step order is permission → If-Match →
  first-save checks → hearing filter → rules. Is `HEARING_DAY_NOT_FOUND` /
  `NOT_MAGISTRATES_HEARING` returned alone (short-circuit) or together with `REASON_*` and
  `TEXT_TOO_LONG`? Is the reference data call skipped when the hearing check already fails? —
  Owner: team · Due: Stage 2.
- **OQ-018 — Emergency switch on save.** The contract and §3.4 say `SUBMISSIONS_DISABLED` applies
  to "save and submit"; §8 says it turns submit off and "the tab and history stay readable". Is it
  in this ticket for save? — Owner: architects / PO · Due: Stage 3.
- **OQ-019 — "Copied from the latest version" (dormant).** The first save after a submit sends a
  whole tree; beyond `based_on_id`, `submission_id` and the reason exemption, is anything copied
  from the version (for example `reason_for_use_text`)? — Owner: architects · Due: before the
  submit ticket.
- **OQ-020 — Reference data timeout value.** "Short timeout" is not quantified (§5). Proposed
  2 s, configurable. — Owner: team · Due: Stage 2.
- **OQ-021 — Withdrawn.** (Raised against an old copy of CLAUDE.md; CLAUDE.md on `main` already matches `V1001` after PR #13.)
- **OQ-022 — Offences added to the hearing since the save.** The service removes items no longer
  in the hearing but does not add new ones (the UI renders from the hearing store). Confirm the
  service never adds offences, defendants or applications to a stored tree. — Owner: team / UI ·
  Due: Stage 2.
- **OQ-023 — CRA-422 has no AC4.** Confirm the gap is a numbering artefact and nothing was
  dropped. — Owner: PO · Due: Stage 3.
- **OQ-024 — Jira and Confluence not read directly.** The story was taken from the brief and the
  LLD from a PDF text extract; no summary comment was posted to CRA-422. Confirm the sources are
  current, and post the summary once this document is approved. — Owner: requester · Due: before
  Stage 3.
