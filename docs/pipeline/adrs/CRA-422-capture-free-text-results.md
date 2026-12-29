# Architecture Decision Records — CRA-422 Capture free-text results (load and save the draft)

> Service: `service-cp-crime-hearing-results-unstructured-drafts` · Jira: CRA-422 (CPR-02) ·
> Taken at Stage 2 (Architecture & Design), resolving the Stage 1 open questions.
> Requirements: [`01-requirements.md`](../CRA-422-capture-free-text-results/01-requirements.md) ·
> Design: [`02-design.md`](../CRA-422-capture-free-text-results/02-design.md)
>
> Each ADR shows its own status: decisions the requester has agreed are marked **Accepted** (team
> review in the docs PR); the rest are **Proposed**. None changes `V1001`, the contract 0.0.3
> operations, the routes or the Drools rules, and none needs a migration.

| ADR | Title | Resolves |
|-----|-------|----------|
| ADR-001 | Keep the announced time as entered in `content`; `announced_time` only when valid | OQ-001 (blocking) |
| ADR-002 | `hasUnsubmittedChanges` and `rules` | OQ-002 (blocking), OQ-004 |
| ADR-003 | Reason for use: proposed dataset, temporary switch, wording, "today", timeout | OQ-003 (blocking), OQ-013, OQ-014, OQ-020 |
| ADR-004 | Hearing outcomes: not found, day not sitting, status mapping, sitting-day date | OQ-005 (blocking), OQ-009 |
| ADR-005 | Court centre and room on the draft row | OQ-008 (blocking) |
| ADR-006 | The hearing check: cloned offences, cascades, empty tree, names and URNs | OQ-010, OQ-011, OQ-012 (blocking), OQ-022 |
| ADR-007 | Magistrates' check from `jurisdictionType` | OQ-007 |
| ADR-008 | If-Match parsing and the order of checks | OQ-016, OQ-017 |
| ADR-009 | Counting 10,000 characters | OQ-015 |
| ADR-010 | Optimistic locking with JPA `@Version`; one synchronous flow per save | design |
| ADR-011 | Outbound HTTP: Apache HttpClient 5, as CDKS (amended 2026-12-24: one client, static builder) | design |
| ADR-012 | What the client sends: check it, drop extras, never fill in | design, OQ-026 |
| ADR-013 | Scope deferrals: discard, emergency switch, copy on first save after submit | OQ-006, OQ-018, OQ-019 |

---

## ADR-001: Keep the announced time as entered in `content`; write `announced_time` only when valid

- **Status:** Accepted — option A, agreed by the requester on 2026-12-23 (team review in the docs PR) · **Date:** 2026-12-23 · **Resolves:** OQ-001
- **Artefacts:** FR-036, AC-045; `02-design.md` §5.1, §5.2, §10

### Context
The contract says a save "keeps whatever was entered" (`DraftContent.announcedTime`, string,
`maxLength` 5, no pattern in the generated model) and a load may return a value that "may not yet be
a valid time" (`Draft.announcedTime`). `ANNOUNCED_TIME_INVALID` is a submit rule only (§3.4, the
`saveDraft` 422 list does not include it). The column `announced_time` is `TIME`, agreed with the
architects and not to be reopened; `"25:99"` or `"9:5"` cannot be stored in it.

### Options
- **A.** Raw string in `content.announcedTime`; `announced_time` = the parsed value when it matches
  the contract's `TimeOfDay` pattern `^([01][0-9]|2[0-3]):[0-5][0-9]$`, else `NULL`. Load returns the
  raw string.
- **B.** Refuse on save with 422 `ANNOUNCED_TIME_INVALID` — contradicts the contract and CRA-422 AC6.
- **C.** Store `NULL` and drop an invalid value — loses user input (AC6).
- **D.** `V1002` changing the column to text — reopens an agreed decision.

### Decision
**A.** `AnnouncedTimes.parse` is strict (exactly `HH:mm`, no lenient `H:m`). A value is never
trimmed or normalised in `content`; absent stays absent. Submit (later ticket) validates the raw
value, and from then on the version's column is authoritative.

### Consequences
- No migration; the contract and the column are both honoured. AC-045: `"10:45"` round-trips and is
  also in the column; `"25:99"` round-trips through `content`, column `NULL`.
- Two places hold the time for a draft; the rule "content is what the user entered, the column is
  the typed copy" must be documented on the entity and kept by submit.
- MI (§4.8) must read the column of **versions**, not drafts.

---

## ADR-002: `hasUnsubmittedChanges` and `rules`

- **Status:** Accepted — as proposed, agreed by the requester on 2026-12-23 (team review in the docs PR) · **Date:** 2026-12-23 · **Resolves:** OQ-002, OQ-004
- **Artefacts:** FR-006, FR-008; AC-001, AC-004, AC-008; `02-design.md` §10

### Context
`hasUnsubmittedChanges` is "whether the draft differs from the last submitted version". Before any
submit there is none; the contract example `SubmissionStateDraft` (first save) shows `true`.
Computing a real difference for an updating draft needs the comparison §4.3 says not to build.
`rules` is "what the user may do now, as the service decides it"; the examples fix three cases;
nothing defines an updating draft, a day the hearing no longer sits (§3.4 "returned read only"), an
empty tree, or the 5-minute send window (`SEND_IN_PROGRESS`, submit only).

### Options
- `hasUnsubmittedChanges`: **(a)** `true` whenever a `DRAFT` row exists; (b) compare trees — not
  decided upstream (§4.3).
- `canSubmit` before submit ships: **(a)** compute as designed; (b) `false` until submit ships (UI
  and service change twice).

### Decision
- `hasUnsubmittedChanges` = `true` when a `DRAFT` row exists, else `false`. Revisit when §4.3 is
  decided.
- With `daySits` = the hearing has a non-cancelled entry for the day:
  `NOT_STARTED` → `canEdit = daySits && magistrates`, `canUpdate = false`, `canSubmit = false`;
  `DRAFT` (before submit or updating) → `canEdit = daySits`, `canUpdate = false`,
  `canSubmit = daySits && tree not empty && latest version not SENDING`;
  `SUBMITTED` → `canEdit = false`, `canUpdate = daySits`, `canSubmit = false`.
- `canSubmit` is computed as designed although `submitVersion` answers 501 until it ships.

### Consequences
- Matches all three contract examples when the hearing sits and the tree is not empty.
- The UI can drive read-only mode for a day no longer sitting without a special case.
- The UI must not treat `canSubmit: true` as proof that submit is live until the submit ticket;
  the UI team should know this (comms, not code).

---

## ADR-003: Reason for use — proposed dataset, temporary switch, wording, "today", timeout

- **Status:** Accepted — option (b), build plus temporary switch, agreed by the requester on 2026-12-23 (team review in the docs PR) · **Date:** 2026-12-23 · **Resolves:** OQ-003, OQ-013, OQ-014, OQ-020
- **Artefacts:** FR-031 to FR-033, NFR-003, NFR-007; AC-038 to AC-042; `02-design.md` §7, §15
- **Deferred (2026-12-29):** the reasons requirements are not final (sub-reasons may be added). CRA-500
  ships a placeholder, `ReasonForUseService`, that checks `REASON_REQUIRED` only and returns no wording.
  The decision below (reference data client, switch, exemption, "today", wording) stands as the
  intended design and is revisited when the requirements are agreed; until then no switch or Flux key exists.

### Context
§5.1 change 2 (TC-8) is proposed, not live: action name, path, media type and fields may change.
Every save needs a valid reason (`REASON_REQUIRED`, `REASON_INVALID`), so without the dataset every
save would fail with 502/503 in any environment where it is missing. A push to `main` deploys, and
CLAUDE.md forbids merging a change that needs something the environments do not have. §2 says the
service sets `reason_for_use_text` from reference data and freezes it on submit, without saying
whether save writes it. "Valid today" is not given a zone; "short timeout" is not quantified.

### Options
- Dataset: (a) build against the proposed shape, client behind an interface, do not deploy until
  TC-8 closes; **(b)** the same plus a temporary switch that, while off, skips `REASON_INVALID`
  (`REASON_REQUIRED` still applies); (c) wait for TC-8.
- Wording on save: **(a)** write it; (b) only submit writes it.
- Today: **(a)** Europe/London date at the request; (b) `{hearingDay}`.

### Decision
- **(b):** `ReferenceDataClient` against the proposed shape (one DTO class to change when TC-8
  confirms), and `CP_UD_REASONS_VALIDATION_ENABLED`, **default `false` in `application.yaml`** (requester's
  change, 2026-12-23): no environment needs a Flux key until TC-8 is live there, and Flux then sets
  it to `true`. The switch is temporary and is removed by a later ticket once the dataset is live
  in every environment. At start-up the service logs once (WARN) when it is off.
- Save writes `reason_for_use_text`: from today's entry when the code is valid; unchanged (the
  stored wording) when the retired-but-already-saved exemption applies; `NULL` when the switch is
  off. Submit re-reads and freezes it.
- "Today" = `LocalDate.now(clock.withZone(Europe/London))` at the time of the request.
- Timeouts: read 2 s, connect 1 s (`CP_UD_REFERENCE_DATA_*`), no retry, no cache.
- The exemption needs no call: a code equal to the one already saved (or, dormant, the latest
  version's when the save starts from it) is accepted with no reference data call.

### Consequences
- Saves work in every environment from the first deploy with no Flux change; reason validation
  turns on per environment by setting the key to `true` in Flux, no code change.
- Risk: validation stays off if nobody turns it on. Mitigated by the start-up WARN, the TC-8
  follow-up that removes the switch, and submit, which always validates the reason.
- Departs from the LLD while the switch is off: an unknown code can be saved (never submitted,
  since submit always validates, §4.3 step 3). Documented here so it is a conscious, temporary
  gap.
- Worst-case save latency is about 5 s + 2 s plus the database, within NFR-003.

---

## ADR-004: Hearing outcomes — not found, day not sitting, status mapping, sitting-day date

- **Status:** Accepted — option D for load (502), agreed by the requester on 2026-12-23 (team review in the docs PR) · **Date:** 2026-12-23 · **Resolves:** OQ-005, OQ-009
- **Artefacts:** FR-009, FR-013, FR-027; AC-009, AC-016, AC-033, AC-034; `02-design.md` §6

### Context
§4.2: "An empty response (hearing not found) fails the request with 422 HEARING_DAY_NOT_FOUND; it
is never read as a hearing with nothing left in it." §3.4 and the `getSubmission` description: "If
the hearing no longer sits on the day, a saved entry is returned read only", and `getSubmission`
declares no 422. Two cases must be told apart: (i) hearing found, day removed, moved or cancelled;
(ii) hearing not found. Hearing's query view (`HearingQueryView.findHearing`) filters by the user's
accessible cases and applications and returns an object with no `hearing` when there is none;
`hearing.get.hearing` is `GET …/hearing-query-api/query/api/rest/hearing/hearings/{hearingId}` with
`application/vnd.hearing.get.hearing+json`. `hearingDays[].sittingDay` is an instant.

### Options for (ii) on load
- **A.** 422 `HEARING_DAY_NOT_FOUND`, adding 422 to `getSubmission` in contract 0.0.4.
- B. 200 with the stored tree unfiltered — bypasses hearing's access filtering. Rejected.
- C. 200 with everything filtered out — contradicts §4.2 ("never read as a hearing with nothing in
  it") and still discloses who saved and when.
- D. 502 `DEPENDENCY_FAILED` (declared in 0.0.3) — semantically wrong for a 4xx condition.

### Decision
- **(i) hearing found, day not sitting:** load → `200`, stored tree filtered against the hearing,
  every `rules` flag `false`; on a `NOT_STARTED` day `200 NOT_STARTED`, every flag `false`. Save
  (every save, not only the first) → 422 `HEARING_DAY_NOT_FOUND`.
- **(ii) hearing not found** (`200` with no `hearing` object, or `404`): **load → 502
  `DEPENDENCY_FAILED`** (option **D**, already declared on `getSubmission` in 0.0.3, so no contract
  change); **save → 422 `HEARING_DAY_NOT_FOUND`** (declared on `saveDraft` in 0.0.3; LLD §4.2).
- Status mapping: `403` → 403 `DEPENDENCY_ACCESS_DENIED`; timeout or connection failure → 503
  `HEARING_UNAVAILABLE`; any network-level failure (connection reset, empty response, refused
  connection) is treated as a timeout (OP-3, agreed 2026-12-23); `401`, other `4xx`, `5xx`, unparseable or unusable body → 502
  `DEPENDENCY_FAILED`. No retry.
- `sittingDay` → its **Europe/London** calendar date (a sitting at 00:30 BST is that London day,
  not the previous UTC day). A day is sitting unless `isCancelled` is `true`.

### Consequences
- No contract change. Hearing access always governs what is returned.
- Load and save answer the same condition differently (502 and 422). Monitoring will count a
  load of a hearing that no longer exists as a dependency failure; accepted by the requester as
  the price of staying on 0.0.3. Revisit if a later contract version adds 422 to `getSubmission`.
- The status mapping and the time zone are assumptions to confirm against SIT (LLD §10 "Data to
  check on SIT"); the WireMock stubs encode them, so a correction is a stub and mapper change.

---

## ADR-005: Court centre and room on the draft row

- **Status:** Accepted — refuse the save, columns stay NOT NULL, agreed by the requester on 2026-12-23 (team review in the docs PR) · **Date:** 2026-12-23 · **Resolves:** OQ-008
- **Artefacts:** FR-013, AC-010; `02-design.md` §6.3, §8.2 S10

### Context
`court_centre_id` and `court_room_id` are `NOT NULL` in `V1001`, so the first save must set them.
The LLD only says submit records "courthouse and room" (§4.3 step 9). Hearing returns
`hearing.courtCentre { id, roomId }` and, per sitting day, `hearingDays[] { courtCentreId,
courtRoomId }` (either may be absent). A Magistrates' hearing with no room allocated is possible in
principle; how often is not known.

### Options
- Source: **(a)** the sitting day's entry, falling back to `hearing.courtCentre`; (b) hearing level
  only.
- Refresh: **(a)** every save; (b) first save only.
- No room anywhere: **A.** refuse the save with 502 `DEPENDENCY_FAILED` (an answer the service
  cannot use) and count it; B. store a sentinel nil UUID — misleading data; **C.** `V1002` making
  `court_room_id` nullable — needs agreement.

### Decision
Source (a), refreshed on every save (a hearing can move court between saves; submit records the
final values anyway). Both columns **stay `NOT NULL`** (no `V1002`): when hearing gives no court
centre or no room for the day, the save is refused with **502 `DEPENDENCY_FAILED`** and nothing is
written, with a WARN log (hearing ID and day only) and the metric
`unstructured_drafts.court_room.missing`. Option C (`V1002`, room nullable) is rejected by the
requester. The LLD (§2, §4.2) is to be updated later to say the draft row records the court centre
and room from the first save.

### Consequences
- No migration. A hearing without a room cannot be saved until it has one; the metric shows how
  often that happens.
- Follow-up: update the LLD (owner: requester) so §2 and §4.2 match this decision.

---

## ADR-006: The hearing check — cloned offences, cascades, empty tree, names and URNs

- **Status:** Accepted — all as proposed, agreed by the requester on 2026-12-23 after confirming the check runs on load and save (LLD §4.1, §4.2) (team review in the docs PR) · **Date:** 2026-12-23 · **Resolves:** OQ-010, OQ-011, OQ-012, OQ-022
- **Artefacts:** FR-021 to FR-026, FR-007; AC-007, AC-023, AC-025 to AC-032; `02-design.md` §9

### Context
§4.2 defines when each item is still in the hearing and that removal cascades, but not: whether
each cloned offence ID is checked (OQ-010); what to do when filtering leaves a selected defendant
with no offences, a case with only unselected defendants, or an empty tree (OQ-012); whether URNs
and names are stored in a draft (OQ-011); whether the service may add items (OQ-022). Structure
rules (§3.3) must hold for a tree the UI sends; the LLD fails only on `HEARING_DAY_NOT_FOUND` (and
`NOTHING_TO_SUBMIT` on submit).

### Decision
1. **Cloned offences are checked by ID** against the hearing's cloned offences for that
   application (`courtApplicationCases[].offences[].id` ∪ `courtOrder.courtOrderOffences[].offence.id`);
   missing ones are removed. The application itself survives with none.
2. **Cascades:** a removed case or defendant takes what sits under it; applications are then
   re-evaluated against the remaining selection.
3. **A selected defendant left with no offences is unselected** (`selected: false`,
   `offences: []`).
4. **A case left with no selected defendant is removed** (with its unselected defendants).
5. **Applications** stay only when in the hearing, the request's subject equals the hearing's and is
   a selected defendant's master defendant ID, and every `linkedCaseIds` entry is a kept case of
   this hearing that the hearing links to the application.
6. **An empty tree after filtering is accepted and stored**; the save succeeds and `canSubmit` is
   `false` (ADR-002).
7. **Never add** an item to the tree.
8. **Names and URNs are not stored** in a draft's `content`; they are added from the same hearing
   response to every load and save response (`caseURN`, else `prosecutionAuthorityReference`;
   `firstName` + upper-cased `lastName`, else organisation name).

### Consequences
- The stored tree always satisfies the §3.3 structure rules except "at least one case or
  application" (decision 6), which is a submit concern.
- Less personal data at rest; names and URNs always current. A submitted version (later ticket)
  stores them as sent (`getVersion`), unaffected by this.
- Decision 5 relies on OQ-025, confirmed by the requester on 2026-12-23: `linkedCaseIds` always holds
  cases of the same hearing, and links to cases outside it are descoped. A sample response had every
  linked case in the hearing too.
- The same offence ID can appear under a case defendant and as a cloned offence of an application
  (seen in the sample response): checks are per scope, never a tree-wide uniqueness rule.

---

## ADR-007: Magistrates' check from `jurisdictionType`

- **Status:** Accepted — `jurisdictionType == MAGISTRATES`, agreed by the requester on 2026-12-23; field confirmed in a sample `hearing.get.hearing` response (team review in the docs PR) · **Date:** 2026-12-23 · **Resolves:** OQ-007
- **Artefacts:** FR-013, AC-015; `02-design.md` §6.3

### Context
The first save "confirms the hearing is Magistrates'" (§4.2 step 3) without naming the field.
`hearing.get.hearing` carries `hearing.jurisdictionType` (`CROWN` or `MAGISTRATES`, core
`JurisdictionType`); the UI hides the tab on `isCrownCourt` (§4.9). Youth and boxwork are PO #8 and
#9.

### Options
**(a)** `jurisdictionType == MAGISTRATES`; (b) look up the court centre's type in reference data —
an extra call and dependency; (c) `!= CROWN` — admits an unknown or future value.

### Decision
(a). A missing or unknown `jurisdictionType` is not Magistrates' (422 `NOT_MAGISTRATES_HEARING`).
Checked on the first save only (FR-013); used on load for `NOT_STARTED` `canEdit` (ADR-002).

### Consequences
Youth court hearings (Magistrates' jurisdiction) are admitted; if PO #8/#9 exclude them, the rule
grows here, in one place.

---

## ADR-008: If-Match parsing and the order of checks

- **Status:** Accepted — as proposed, agreed by the requester on 2026-12-23 (team review in the docs PR) · **Date:** 2026-12-23 · **Resolves:** OQ-016, OQ-017
- **Artefacts:** FR-011, FR-012, FR-034; AC-011 to AC-013, AC-035, AC-043; `02-design.md` §8

### Context
The contract makes `If-Match` `required: true`; Spring raises `MissingRequestHeaderException`, which
must become 428 (not 400). Weak, unquoted, `*` and non-numeric values are undefined. The LLD's step
order is permission → If-Match → first-save checks → hearing filter → rules, and does not say which
422s combine or whether reference data is called when a hearing rule already failed. A 409 body
names a user ID and a time.

### Decision
- **Parsing:** blank → 428 `PRECONDITION_REQUIRED`; `"N"` or `N` (1 to 9 digits) → N; anything else
  (`W/"N"`, `*`, lists, letters) never matches → 409 `DRAFT_CHANGED`. RFC 9110 requires strong
  comparison for `If-Match`, so a weak tag cannot match; `*` would make the update unconditional,
  which the API does not offer.
- **Order:** filters (401/403/415/406) → binding (428 for missing `If-Match`, 400 for path or body)
  → structure rules (400) → **hearing call** (403/502/503) → **If-Match comparison** (409) → all
  business rules together (422: hearing day, Magistrates', text length, reason required, then the
  reference data call for reason valid) → hearing filter → write (409 on race).
- **All 422s together:** every rule is evaluated even when a hearing rule failed, so one response
  lists everything (FR-034). The reference data call is skipped only when the reason is blank,
  exempt, or the switch is off.

### Consequences
- The hearing call is made before the If-Match comparison (departing from the LLD's step order):
  a stale save costs one hearing call, and a 409 never reaches a user hearing refuses (NFR-004).
- A 422 never hides a 409: stale requests get 409 first, so the UI reloads before showing rule
  errors that may no longer apply.

---

## ADR-009: Counting 10,000 characters

- **Status:** Accepted — `String.length()`, agreed by the requester on 2026-12-23 (team review in the docs PR) · **Date:** 2026-12-23 · **Resolves:** OQ-015
- **Artefacts:** FR-030, AC-037

### Context
Java `String.length()` counts UTF-16 code units; code points differ for emoji and some scripts. The
UI uses the GOV.UK character count, which counts the textarea value's `length` (UTF-16 code units).

### Decision
`text.length() > 10000` → `TEXT_TOO_LONG`. No normalisation (line endings arrive as `\n` in JSON).

### Consequences
Service and UI agree on the boundary (AC-037: 10,000 saves, 10,001 fails). A text full of emoji
reaches the limit sooner than its visible length suggests, as it does in the UI.

---

## ADR-010: Optimistic locking with JPA `@Version`; one synchronous flow per save

- **Status:** Accepted — option B (JPA `@Version`), agreed by the requester on 2026-12-23 (team review in the docs PR) · **Date:** 2026-12-23 · **Resolves:** design (FR-012, FR-014, FR-017, NFR-002)
- **Artefacts:** `02-design.md` §3.3, §5.3, §5.4, §13

### Context
§2 requires every update to be conditional on `status = 'DRAFT'` and the expected `row_version`,
with 409 when no row matches; two concurrent first saves are separated by the partial unique index.
The contract needs the result in the same response: 200 with the full state and the new ETag, or
409, 422 or 403. So save is one synchronous flow (hearing call, checks, write, response). The task
manager is not used: it is for work after the response (submit's email, as in CDKS).

### Options
- A. Explicit JPQL bulk update `… WHERE id = ? AND status = 'DRAFT' AND row_version = ?`.
- **B.** JPA `@Version` on `row_version`, with the status checked on the managed entity.
- C. `SELECT … FOR UPDATE`, a pessimistic lock across the comparison.

### Decision
**B.** The requester chose JPA `@Version` so that save is one plain flow: service, entity, respond.
- `Submission.rowVersion` is `@Version Integer`. Hibernate's update is
  `UPDATE submission SET …, row_version = v + 1 WHERE id = ? AND row_version = v`.
- **One request, one write transaction.** `SubmissionService.saveDraft` calls hearing (and
  reference data) first, outside any transaction, then calls `SubmissionWriter.save(…)`
  (`@Transactional`). In it, the writer loads the day's draft as a managed entity, compares
  `If-Match` with `rowVersion` (409 `DRAFT_CHANGED` if different), applies the new values and
  flushes. If another save committed in between, the version check matches no row and Hibernate
  throws `ObjectOptimisticLockingFailureException` → 409 `DRAFT_CHANGED`, with the winner read
  again for `updatedBy`/`updatedAt`.
- **`status = 'DRAFT'`:** the writer only ever loads the row with `status = DRAFT`, in the same
  transaction as the update. Every change to a row bumps `row_version` (including submit's later
  change to `SUBMITTED`), so a save racing a submit fails the version check. FR-017 holds without
  `status` in the `WHERE`.
- **First save:** a new `Submission` with `rowVersion = 1` (ETag `"0"` means no draft yet). It is
  saved with `EntityManager.persist` (or by making the entity `Persistable<UUID>`), **not** Spring
  Data `save()`, which treats a non-null version as an existing row and would merge. Hibernate keeps
  a non-null initial version on persist. `SubmissionRepositoryIT` proves the stored value is `1`.
- **Concurrent first save:** the one-draft index refuses the second insert →
  `DataIntegrityViolationException` → 409 `DRAFT_CHANGED` (unchanged from the original design).
- **First save after a submit (dormant):** a new row with `rowVersion` = the previous row's + 1,
  persisted the same way, so the ETag never goes back.
- **Save racing a save and submit (insert paths):** if someone else saves and submits between the
  caller's read and its insert, no `DRAFT` row is left for the one-draft index to refuse. So the
  insert transaction, after its flush, reads the day's latest `SUBMITTED` row again and rolls back
  with 409 `DRAFT_CHANGED` unless it is still the one the save was based on (none for a first save).
  The flush comes first so the new row already holds the one-draft slot: another draft insert waits
  on it, and a submit in progress makes the insert wait until it commits, so the re-check (a new
  snapshot per statement under READ COMMITTED) sees it. No lock and no change to submit are needed,
  as long as submit only ever turns a `DRAFT` row into `SUBMITTED`. The update path is already safe:
  submit removes the draft or bumps its version.

### Consequences
- Less code than a bulk update (no JPQL update, no manual JSON binding); the entity is the single
  write path.
- The draft is read twice per save (once for the state, once managed in the write transaction). This
  is acceptable: both are primary-key or index reads.
- Submit (later ticket) bumps `row_version` when it sets `SUBMITTED`; that row no longer drives an
  ETag, so this is harmless. Submit must also load and save the entity, not bulk-update it.
- Persisting new rows needs care (persist, not merge); covered by the IT above.

---

## ADR-011: Outbound HTTP — Apache HttpClient 5, as CDKS

- **Status:** Accepted — follow CDKS (Apache HttpClient 5), agreed by the requester on 2026-12-23 (team review in the docs PR); **amended 2026-12-24** (one client and the static builder, exactly as CDKS) · **Date:** 2026-12-23 · **Resolves:** design (FR-020, NFR-003)
- **Artefacts:** `02-design.md` §4, §6, §7, §17, §19

### Context
CDKS builds its clients in `http/RestClientFactoryConfig`: a `PoolingHttpClientConnectionManager`
and `CloseableHttpClient` (Apache HttpClient 5) behind an `HttpComponentsClientHttpRequestFactory`,
wired into `RestClient` as one `cqrsRestClient`. This service needs two timeouts (hearing 5 s,
reference data 2 s) and no retries on user calls (LLD §5), and should keep OpenTelemetry tracing
and `http.client.requests` metrics. Apache HttpClient 5 is not on this service's classpath yet.

### Options
- **A.** Follow CDKS: Apache HttpClient 5 with a pooled connection manager.
- B. Spring Boot's `RestClient.Builder` over the JDK `HttpClient`: no new dependency, but differs
  from CDKS.

### Decision
**A**, because CDKS is the standard for this service.
- Add `org.apache.httpcomponents.client5:httpclient5` to `gradle/libs.versions.toml` (Dependabot
  raises updates) and the dependency set.
- `http/RestClientFactoryConfig`, as in CDKS: one pooled connection manager and
  `CloseableHttpClient`, with **automatic retries switched off** (`disableAutomaticRetries()`).
  HttpClient 5 otherwise retries idempotent requests such as these GETs on I/O errors, which LLD §5
  forbids for user calls.
- Two `RestClient` beans, `hearingRestClient` (connect 2 s, read 5 s) and `referenceDataRestClient`
  (connect 1 s, read 2 s), each from its own `HttpComponentsClientHttpRequestFactory` with those
  timeouts. Both are built from Spring Boot's injected `RestClient.Builder` (cloned) rather than the
  static `RestClient.builder()`, so tracing and `http.client.requests` metrics are kept. That is
  the only difference from CDKS, and it is recorded in `02-design.md` §19.
- Client classes and properties follow CDKS naming (`HearingClient`, `HearingClientImpl`,
  `HearingClientConfig`, `CQRSClientProperties`, `CJSCPPUID` header), registered once.

### Consequences
- One new dependency, the same one CDKS uses; the team knows the stack.
- No hidden retries, so a slow hearing costs one 5-second wait, not two.

### Amendment (2026-12-24, CRA-497 implementation)
The requester asked for the client stack to be exactly CDKS's, so two points of the decision above
are replaced:
- **One `cqrsRestClient`, as CDKS**, not two: its timeouts are `cqrs.client.connect-timeout-ms` and
  `read-timeout-ms` (`CP_UD_CQRS_CONNECTION_TIMEOUT_MS` 2 s, `CP_UD_CQRS_READ_TIMEOUT_MS` 5 s),
  shared by hearing and, from Story 6, reference data. The client settings live in
  `application-clients.yml`, as CDKS's do.
- **The static `RestClient.builder()`, as CDKS**, not Boot's `RestClient.Builder`. Spring Boot 4
  provides that builder only with `spring-boot-starter-restclient`, which CDKS does not use.
  Consequence: outbound calls carry no `http.client.requests` metric and no automatic trace
  propagation. To restore both later, add the starter and build `RestClientFactory` clients from
  the injected builder (cloned).

Unchanged: Apache HttpClient 5 with a pooled connection manager, automatic retries off, the client
beans registered once, CDKS's names. CDKS's payload debug-logging interceptor is not copied
(NFR-001).

---

## ADR-012: What the client sends: check it, drop extras, never fill in

- **Status:** Accepted — agreed by the requester on 2026-12-23 (team review in the docs PR) · **Date:** 2026-12-23 · **Resolves:** design (FR-028), raises OQ-026
- **Artefacts:** `02-design.md` §11.1, §15; ADR-006

### Context
The contract's request schemas are `additionalProperties: false`, but Spring Boot's Jackson ignores
unknown properties by default. The draft is checked against the hearing (LLD §4.2), and URNs and
names come from the hearing response, not the client. The hearing response is large and changes.
The generated `DraftContent` initialises `cases` and `applications` to empty lists, so a missing
array cannot be told from an empty one.

### Decision
One principle for everything the client sends: **check what it gives, drop what it gives extra,
never fill in what it leaves out.**
- **IDs** of cases, defendants, offences, applications and cloned offences are checked against the
  hearing. An ID not in the hearing is dropped (ADR-006). The client may send every ID in the
  hearing or a subset; a subset is saved as sent, and the service never adds items from the hearing.
- **Unknown JSON properties are dropped:** Spring's default (`fail-on-unknown-properties: false`)
  is kept, so an extra property is ignored and the save goes ahead. This replaces the earlier
  proposal to answer 400.
- **URNs and names** (`caseUrn`, `name`, read-only in the contract) are never taken from the
  client. They are filled from the same hearing response, for the items kept.
- Client DTOs (hearing, reference data) are `@JsonIgnoreProperties(ignoreUnknown = true)`.
- Missing `cases`/`applications` are treated as empty; the structure rule still refuses a body
  with neither (400). OQ-026 asks the contract owner to generate the lists without defaults.
- Still 400 `INVALID_REQUEST`: not JSON, a wrong type, an unknown enum value, missing required
  fields, values over a schema limit, and broken tree structure rules.

### Consequences
- The service departs from `additionalProperties: false` on purpose: extras are ignored rather than
  refused, the same way extra IDs are removed rather than refused.
- A misspelt property from the UI is lost silently; the UI's own tests must cover the request shape.

---

## ADR-013: Scope deferrals — discard, emergency switch, copy on first save after submit

- **Status:** Accepted — as proposed, agreed by the requester on 2026-12-23 (team review in the docs PR) · **Date:** 2026-12-23 · **Resolves:** OQ-006, OQ-018, OQ-019
- **Artefacts:** FR-016, FR-041; `02-design.md` §5.4, §14

### Decision
- **OQ-006:** `discardDraftChanges` stays not overridden (501) in this ticket; it is only reachable
  with an updating draft, which needs submit.
- **OQ-018:** the `SUBMISSIONS_DISABLED` switch is built with submit (§8: it turns submit off and
  "the tab and history stay readable"). Save does not honour it in this ticket.
- **OQ-019 (dormant):** the first save after a submit copies from the latest version only
  `submission_id`, `based_on_id` (its `id`), `row_version + 1`, the reason exemption, and its
  `reason_for_use_text` when the saved reason equals the version's. The tree, priority and time are
  the request's, checked as any save.

### Consequences
The dormant path is built and tested against seeded rows (AC-020) and needs no change when submit
ships, unless the architects answer OQ-019 differently.
