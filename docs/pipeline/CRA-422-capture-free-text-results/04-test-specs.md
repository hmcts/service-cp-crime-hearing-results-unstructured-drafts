# Test Specs: CRA-422 — Capture free-text results from a hearing (backend: load and save the draft)

> **Stage 4 — Test specifications** · Service: `service-cp-crime-hearing-results-unstructured-drafts`
> **Jira: [CRA-422](https://hmcts.atlassian.net/browse/CRA-422)** (CPR-02) · Programme: CRA-216
> Branch: `docs/CRA-422-DOCS` · Input: [`00-input-brief.md`](00-input-brief.md) ·
> Requirements: [`01-requirements.md`](01-requirements.md) (FR-001 to FR-041, NFR-001 to NFR-010,
> AC-001 to AC-050) · Design: [`02-design.md`](02-design.md) ·
> ADRs: [`../adrs/CRA-422-capture-free-text-results.md`](../adrs/CRA-422-capture-free-text-results.md)
> (ADR-001 to ADR-013, all **Accepted** by the requester on 2026-12-23; not reopened here).
> Where an ADR and the text of 01 or 02 differ, **the ADR wins** and the scenario follows the ADR.
>
> **ADR-003 updated by the requester:** `CP_UD_REASONS_VALIDATION_ENABLED` now **defaults to
> `false`** in `application.yaml` (reason validation off unless an environment sets it `true` once
> TC-8 is live there; the switch is removed by a later ticket). Design §15 still shows `:true`; the
> ADR wins. So the **default test context runs with the switch off** (`REASON_REQUIRED` enforced,
> `REASON_INVALID` skipped, no reference data call, `reason_for_use_text` `NULL`, one start-up line
> saying validation is off), and every switch-on scenario sets it `true` explicitly in a dedicated
> IT, `SaveDraftReasonsIT` (`@TestPropertySource(properties =
> "unstructured-drafts.reasons-validation-enabled=true")`, the property `CP_UD_REASONS_VALIDATION_ENABLED`
> feeds).
>
> **Written prospectively — no implementation exists yet.** `SubmissionController` still answers
> 501 for both operations (CRA-475). Every scenario below states **"To be proven by:"**: a plan for
> a test to write, not a report of a test that passed. Nothing in this document is evidence of
> coverage. None of the named test classes exists on this branch, and none can compile until
> Stage 5 lands the production classes of design §4.
>
> **This PR is docs only.** No Java, test, resource, WireMock, Gradle, script or CLAUDE.md file is
> changed by it. The inventory below lists the files Stage 5 creates or changes.

---

## 0. Conventions — this repo's CLAUDE.md wins over CDKS

CDKS (`cp-case-document-knowledge-service`) is the pattern standard for test *structure* (header
block, inventory table, prospective "To be proven by:" lines, per-story scenarios, coverage
summary). Where its conventions differ from this repo's CLAUDE.md, **CLAUDE.md wins**:

| Topic | CDKS | This repo (used here) |
|---|---|---|
| Source sets | `src/test` (unit) + `src/integrationTest` (live tests, own Gradle task) | **one source set, `src/test`**; integration tests are named `*IT` and run in `./gradlew test` |
| Test method names | `should<Outcome>_when<Condition>`, `<task>_<behaviour>` | **`{action}_{scenario}_should_{expectation}`** (underscores only in tests; camelCase inside each segment) |
| Database in tests | Testcontainers Postgres 16 | Testcontainers **Postgres 17**; **every `@SpringBootTest` has `@Import(PostgresTestConfiguration.class)`** |
| External HTTP | mocked `RestClient` in unit tests, static WireMock mappings in live tests | **WireMock** for both client tests (no Spring context) and ITs; shared stubs in `docker/wiremock` (also used by local compose) |
| Coverage gate | JaCoCo thresholds | JaCoCo ratchet in `gradle/github/test.gradle`, **0.90 line and 0.90 branch**, may rise, never fall |

Other rules every test below keeps:
- **Synthetic data only.** Every ID is a hard-coded synthetic UUID or `UUID.randomUUID()`; names,
  URNs, wording and text are obviously invented (`Alexa SYNTHETICA`, `TESTURN0001`,
  `SYNTH-TEXT-…`). No real hearing data, no real user IDs.
- **IT isolation.** Spring caches contexts, so ITs sharing a configuration share one Postgres
  container. Each IT clears the tables in `@BeforeEach` (`TRUNCATE submission_email, submission
  CASCADE`; `fk_sub_based_on` is self-referencing) and calls `WIREMOCK.resetRequests()` (and
  `resetToDefaultMappings()` when it registered per-test stubs).
- **IT wiring.** Each IT starts its WireMock with `usingFilesUnderDirectory("docker/wiremock")`, as
  `StubControllersIT` does, and registers in `@DynamicPropertySource`:
  `authz.http.identity-url-template` (existing), `cqrs.client.base-url` = `WIREMOCK.baseUrl()`,
  `cqrs.client.hearing.read-timeout-ms` = `500`, `cqrs.client.referencedata.read-timeout-ms` =
  `300` (so timeout scenarios finish in well under a second).
- **Reason validation switch.** Every IT except `SaveDraftReasonsIT` runs with the default
  (`false`) and asserts **0** reference data requests on save. `SaveDraftReasonsIT` sets it `true`
  with `@TestPropertySource` (its own cached context) and holds every scenario that needs a
  reference data call.
- **Problem bodies.** Every error assertion in an IT also checks `Content-Type:
  application/problem+json`, `type`, `title`, `status` and `code` (AC-047), through one helper
  (`support/ProblemAssertions`).
- **Dependency counts.** Every IT scenario asserts how many requests reached the hearing and
  reference data stubs (`WIREMOCK.verify(exactly(n), getRequestedFor(urlPathEqualTo(…)))`),
  including `0` where the order of checks says the call must not happen (NFR-002, ADR-008).

Not produced, and why: no Gherkin `.feature` files (this service has no Cucumber; the scenarios
below are written Given/When/Then and are implemented as JUnit 5 tests). No Pact tests: the two
dependencies are CQRS query APIs, and the WireMock client tests (TS-301 to TS-309, TS-610) pin the
consumer side of both; the REST contract this service provides is pinned by the generated
interfaces and `ApiContractTest`. No accessibility tests: backend only (NFR-010).

---

## 1. Test inventory — files to create or change (Stage 5)

Paths are under `src/test/java/uk/gov/hmcts/cp/unstructureddrafts/` unless they start with
another top-level directory. "Tier": **unit** (no Spring context, Mockito/AssertJ), **client**
(WireMock, no Spring context), **IT** (`@SpringBootTest(webEnvironment = RANDOM_PORT)` +
`@Import(PostgresTestConfiguration.class)` + WireMock), **smoke** (`scripts/container-smoke.sh`).

| Tier | File | New / changed | Story (§21) |
|---|---|---|---|
| unit | `util/EntityTagsTest.java` | new | 1 |
| unit | `controllers/GlobalExceptionHandlerTest.java` | new | 1 |
| unit | `controllers/SubmissionControllerTest.java` | new | 4, 5 |
| unit | `domain/SubmissionTest.java` (`Persistable.isNew`) | new | 2 |
| unit | `domain/content/SubmissionContentTest.java` (`toString` prints IDs only) | new | 2 |
| unit | `services/DayStateTest.java` | new | 2 |
| unit | `clients/hearing/mapper/HearingDtoMapperTest.java` | new | 3 |
| unit | `services/HearingCheckServiceTest.java` | new | 3 |
| unit | `services/mapper/SubmissionStateMapperTest.java` (design 10 table, version summary; replaces the planned assembler, draft and version summary mapper tests) | new | 4 |
| unit | `services/SubmissionServiceTest.java` (load order) | new | 4 |
| IT | `integration/GetSubmissionIT.java` | new | 4 |
| unit | `services/ReasonForUseServiceTest.java` | new | 6 |
| unit | `clients/config/ClientsConfigTest.java` (`ApplicationContextRunner`, property binding) | new | 6, 7 |
| unit | `services/AnnouncedTimesTest.java` | new | 5 |
| unit | `services/DraftStructureValidatorTest.java` | new | 5 |
| unit | `services/DraftRulesValidatorTest.java` | new | 5 |
| unit | `services/mapper/DraftContentMapperTest.java` | new | 5 |
| unit | `services/SubmissionServiceTest.java` (order of checks, mocks) | new | 5 |
| client | `clients/hearing/HearingClientImplTest.java` (also the correlation ID, TS-308) | new | 3 |
| IT | `integration/HearingCheckIT.java` | new | 3 |
| support | `support/HearingFixture.java` (IDs of `hearing-magistrates.json`) | new | 3 |
| client | `clients/referencedata/ReferenceDataClientImplTest.java` | new | 6 |
| IT | `integration/SubmissionRepositoryIT.java` | new | 2 |
| IT | `integration/GetSubmissionIT.java` | new | 4 |
| IT | `integration/SaveDraftIT.java` | new | 5, 6 |
| IT | `integration/SaveDraftReasonsIT.java` (own context: `reasons-validation-enabled=true` via `@TestPropertySource`; reference data scenarios) | new | 6 |
| IT | `integration/ConcurrentSaveIT.java` | new | 5 |
| IT | `integration/SaveDraftDormantIT.java` (seeded `SUBMITTED` rows; load and save) | new | 4, 5 |
| IT | `integration/RoundTripIT.java` | new | 7 |
| IT | `integration/ConnectionUsageIT.java` (no connection held during the hearing call) | new | NFR |
| IT | `integration/StubControllersIT.java` | **changed** (GET 200, PUT 400, others still 501) | 4, 5 |
| IT | `integration/AuthorisationIT.java`, `integration/AuditConfigurationIT.java`, `integration/ActuatorIntegrationTest.java`, `contract/ApiContractTest.java`, `filters/ActionHeaderFilterTest.java`, `controllers/accesscontrol/PermissionConstantsTest.java`, `logging/JunitLoggingTest.java` | **unchanged — run as regression** | — |
| support | `support/HearingFixtures.java` (fixture IDs and names as constants) | new | 3 |
| support | `support/DraftBodies.java` (synthetic `DraftContent` JSON builders) | new | 5 |
| support | `support/SubmissionRows.java` (`JdbcTemplate` seeding of `DRAFT`/`SUBMITTED`/`submission_email` rows that satisfy the `V1001` checks; row snapshots for before/after comparison) | new | 2 |
| support | `support/ProblemAssertions.java` | new | 1 |
| resource | `src/test/resources/application.properties` (`UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID=22222222-2222-4222-8222-222222222222`) | new | 6 |
| fixture | `docker/wiremock/mappings/*.json`, `docker/wiremock/__files/*.json` (§2) | new | 3, 6 |
| smoke | `scripts/container-smoke.sh` (admitted `getSubmission` expects 200) | **changed** | 4 |
| config | `docker-compose.yml` (`UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID` for `app`, needed by the smoke; optionally `CP_UD_REASONS_VALIDATION_ENABLED=true` so the local stack exercises the reasons stub — the default is `false`) | **changed** | 7 |
| gate | `gradle/github/test.gradle` (thresholds raised if the new code allows; never lowered) | changed only to raise | NFR |

---

## 2. WireMock fixtures (synthetic data only)

All in `docker/wiremock` (shared by the ITs and local compose). Per-test variants are registered
through the `WireMockServer` API at a higher priority, so the files stay a working local stack.

### 2.1 Users (existing, unchanged)

| User | UUID | usersgroups stub |
|---|---|---|
| CPR user | `11111111-1111-4111-8111-111111111111` | CPR permission |
| System user | `22222222-2222-4222-8222-222222222222` | System Users; also the configured `UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID` in tests and compose |
| Other user | `33333333-3333-4333-8333-333333333333` | no permission (default stub) |
| Earlier saver U2 | `44444444-4444-4444-8444-444444444444` | none needed: only ever written to `updated_by` in seeded rows |

### 2.2 IDs used in the hearing fixtures

> **Update (CRA-497, 2026-12-24).** `hearing-magistrates.json` (H1) is now the SIT sample answer
> with synthetic personal values, as the requester asked, so the ITs run on the real structure. Its
> IDs are named in `support/HearingFixture` and described with the Story 3A/3B specs (§3). The
> symbols in the table below are the synthetic shapes the later stories still need beyond the
> sample (a second sitting day, a defendant that is an organisation, a case with only an SPI
> reference, a cloned offence under `courtApplicationCases[].offences`). Stories 4, 5 and 7 either
> use the sample's IDs from `HearingFixture` where they fit, or add a body of their own (a separate
> hearing ID) for a shape the sample lacks; they record which in their PR.

| Symbol | UUID | Meaning |
|---|---|---|
| H1 | `7f1c2a4e-0000-4000-8000-000000000001` | Magistrates' hearing (the ID `StubControllersIT` and `container-smoke.sh` already use) |
| C1, C2 | `ca5e0000-0000-4000-8000-000000000001`, `…002` | cases in H1 |
| C9 | `ca5e0000-0000-4000-8000-000000000009` | a case in no hearing (sent by a client, must be removed) |
| D1 | `def00000-0000-4000-8000-000000000001` | defendant on C1; `id` = `masterDefendantId` (M1) |
| D2 | `def00000-0000-4000-8000-000000000002` | defendant on C1; `masterDefendantId` M2 `ad000000-0000-4000-8000-000000000002` (**`id` ≠ `masterDefendantId`**) |
| D3 | `def00000-0000-4000-8000-000000000003` | defendant on C2; `masterDefendantId` M1 (same person as D1, on another case) |
| O11, O12, O13 | `0ff00000-0000-4000-8000-000000000011`, `…012`, `…013` | offences of D1 on C1 |
| O21 | `0ff00000-0000-4000-8000-000000000021` | offence of D2 on C1 **and** the cloned offence of A1 (same ID in both places) |
| O31 | `0ff00000-0000-4000-8000-000000000031` | offence of D3 on C2 |
| O91 | `0ff00000-0000-4000-8000-000000000091` | cloned offence of A2 (under `courtApplicationCases[].offences`) |
| O99 | `0ff00000-0000-4000-8000-000000000099` | an offence in no hearing |
| A1 | `a9900000-0000-4000-8000-000000000001` | active order breach application; subject `{ id: S1, masterDefendant.masterDefendantId: M2 }` (**`subject.id` ≠ M2**); linked case C1 via `courtApplicationCases[].prosecutionCaseId`; cloned offence O21 in `courtOrder.courtOrderOffences[].offence.id`; `courtApplicationCases[].offences` absent |
| A2 | `a9900000-0000-4000-8000-000000000002` | application; subject master defendant M1 (`subject.id` S2); linked case C2; cloned offence O91 under `courtApplicationCases[].offences` |
| A9 | `a9900000-0000-4000-8000-000000000009` | an application in no hearing |
| S1, S2 | `5b000000-0000-4000-8000-000000000001`, `…002` | application subject party IDs (never used for matching) |
| CC1, CR1 | `c0000000-0000-4000-8000-000000000001`, `c1000000-0000-4000-8000-000000000001` | court centre and room on H1's 2026-12-01 `hearingDays[]` entry |
| CCH, CRH | `c0000000-0000-4000-8000-000000000002`, `c1000000-0000-4000-8000-000000000002` | `hearing.courtCentre.id` / `.roomId` of H1 (fallback) |
| CR2 | `c1000000-0000-4000-8000-000000000003` | a different room (per-test variant, ADR-005 refresh) |

Names and URNs (H1): D1 and D3 are `personDefendant.personDetails` `Alexa` / `Synthetica`
(displayed `Alexa SYNTHETICA`); D2 is `legalEntityDefendant.organisation.name` `Synthetic Widgets
Ltd`; C1 has `caseURN` `TESTURN0001`; C2 has no `caseURN` and `prosecutionAuthorityReference`
`TESTPAR0002`. Every fixture body also carries fields the DTOs do not map (for example
`hearingLanguage`, `defenceCounsels`, `judiciary`) to prove `ignoreUnknown` (ADR-012).

### 2.3 Hearing stubs

Matched on `urlPath` `/hearing-query-api/query/api/rest/hearing/hearings/<id>`, method `GET`.

| Mapping / body file | Hearing ID | Answer | Used by |
|---|---|---|---|
| `hearing-magistrates.json` | H1 | 200; the SIT sample answer with synthetic personal values (design §6.3, §16): `MAGISTRATES`; 2026-08-13 sitting with its court centre and room; three cases, two applications (`HearingFixture`). **The only hearing stub file from CRA-497**; the rows below are added by the story whose IT first needs them | `HearingCheckIT`; most later ITs |
| `hearing-crown.json` | `…000000000002` | 200; `CROWN`; 2026-12-01 sitting, CC1/CR1; case C1 with D1/O11 | TS-411, TS-505, TS-506, TS-518, TS-519 |
| `hearing-not-sitting.json` | `…000000000003` | 200; `MAGISTRATES`; 2026-12-01 `isCancelled: true`, 2026-12-05 sitting; case C1 with D1/O11 | TS-406, TS-407, TS-507, TS-517 |
| `hearing-not-found.json` | `…000000000004` | 200, body `{}` | TS-408, TS-508 |
| `hearing-forbidden.json` | `…000000000005` | 403 | TS-409, TS-509, TS-514, TS-515 |
| `hearing-timeout.json` | `…000000000006` | 200 (H1's body) after `fixedDelayMilliseconds: 7000` | TS-410, TS-509 |
| `hearing-error.json` | `…000000000007` | 500, body containing the marker `SYNTH-HEARING-ERROR-BODY` (must never reach a log) | TS-410, TS-509, TS-801 |
| `hearing-unparseable.json` | `…000000000008` | 200, `Content-Type: application/json`, body `not json` | TS-410, TS-509 |
| `hearing-404.json` *(beyond design §16)* | `…000000000009` | 404 | TS-408, TS-508 |
| `hearing-no-room.json` *(beyond §16)* | `…00000000000a` | 200; `MAGISTRATES`; 2026-12-01 sitting with `courtCentreId` CC1 and no `courtRoomId`; `courtCentre {CC1}` with no `roomId`; case C1 with D1/O11 | TS-402, TS-504 |
| `hearing-fault.json` *(beyond §16)* | `…00000000000b` | `"fault": "EMPTY_RESPONSE"` (an I/O failure Apache HttpClient 5 retries by default) | TS-410, TS-509 |
| `hearing-bst-edge.json` *(beyond §16)* | `…00000000000c` | 200; `MAGISTRATES`; one day `2026-06-30T23:30:00.000Z` (a London sitting on 2026-07-01, BST), CC1/CR1; case C1 with D1/O11 | TS-311, TS-412 |

Per-test variants (WireMock API, priority 1, reset after each test): H1 without `jurisdictionType`
(TS-505); H1 with the 2026-12-01 room changed to CR2 (TS-503); H1 without O12 (TS-707); `401`,
`400`, `502`, `503` with `Retry-After: 1`, and `"fault": "CONNECTION_RESET_BY_PEER"` (client tier,
TS-306, TS-307); `hearing` object without `id` (TS-307).

**Breach application shapes:** the sample puts the breach's cloned offence in
`courtOrder.courtOrderOffences[].offence`, with **the same offence ID as an offence under a case
defendant** (case 3's), and its other application has no cloned offences. The
`courtApplicationCases[].offences` location is covered by the mapper's unit tests (TS-314) and, if a
later IT needs it end to end, by a body of that story's own.

### 2.4 Reference data stubs (reasons for use)

Matched on `urlPath` `/referencedata-query-api/query/api/rest/referencedata/unstructured-draft-reasons`
(any `date`).

| Mapping / body file | Match | Answer | Used by |
|---|---|---|---|
| `referencedata-unstructured-draft-reasons.json` | priority 1, header `CJSCPPUID` = `2222…` | 200; `{ "unstructuredDraftReasons": [ … ] }` with the four CRA-485 entries of LLD §5.1 (`COMPLEXITY`, `MANDATED_HIGH_RISK_RESULT`, `REASONABLE_ADJUSTMENT`, `VOLUME_IN_COURTROOM`; fields `id`, `reasonCode`, `reasonText`, `subReason` (array of strings, on `MANDATED_HIGH_RISK_RESULT` only), `seqNo`, `includeInNotifications`, `validFrom`, `validTo`; synthetic `id`s), plus one unmapped field per entry. `support/HearingFixtures` names `VOLUME_IN_COURTROOM` as `RETIRABLE_CODE`. A second code, `VALID_CODE`, is `COMPLEXITY` | `SaveDraftReasonsIT`, client tests; local compose only when the switch is set `true` |
| `referencedata-unstructured-draft-reasons-other-user.json` | priority 5, any other `CJSCPPUID` | 403 | TS-603 (proves the caller's ID is never sent) |

Per-test variants (WireMock API, priority 1): the list without `VOLUME_IN_COURTROOM` ("retired", TS-604,
TS-605, TS-606, TS-546); `fixedDelayMilliseconds: 2000` (timeout, TS-609); 500 (TS-609); 404;
body `not json`; an entry without `reasonCode` (TS-610); `"fault": "EMPTY_RESPONSE"` (TS-610).
`NOT_A_REASON` and `OLD_REASON` are never in any list.

### 2.5 Request bodies (`support/DraftBodies`)

| Body | Content |
|---|---|
| **B-FULL** | `reasonForUse` `VALID_CODE`, `priority` `URGENT`, `announcedTime` `"10:45"`; `cases`: C1 [D1 selected (O11 text `SYNTH-TEXT-O11`, O12, O13), D2 selected (O21 text `SYNTH-TEXT-O21-CASE`)], C2 [D3 selected (O31)]; `applications`: A1 (subject M2, `linkedCaseIds` [C1], text `SYNTH-TEXT-A1`, offences [O21 text `SYNTH-TEXT-O21-CLONED`]), A2 (subject M1, linked [C2], offences [O91]). Offence `number`/`title`/`wording` synthetic (`SYNTH-TITLE-…`, `SYNTH-WORDING-…`) |
| **B-MIN** | `reasonForUse` `VALID_CODE`; C1 [D1 selected (O11 text `SYNTH-TEXT-MIN`)]; `applications: []` |

---

## 3. Scenarios

Grouped by the story areas in the order of design §21: Story 1 → 2 → 3 → 4 → 6 → 5 → 7, then
non-functional checks. "Refs" lists AC, FR, NFR and ADR. A scenario's **Tier** is where its
primary proof sits; a second tier is named when the scenario needs both.

### Story 1 — Problem details, error mapping, `EntityTags`
**Jira: [CRA-495](https://hmcts.atlassian.net/browse/CRA-495) (Story 1)**

**TS-101 — `If-Match` parsing**
- Refs: AC-011, AC-012, AC-013 · FR-011, FR-012 · ADR-008 · Tier: unit
- **Given** `EntityTags.parseIfMatch(raw)` **When** called with each form **Then** `"6"` → 6; `6` → 6;
  `  "6"  ` → 6 (trimmed); `"0"` → 0; `"123456789"` → 123456789; `W/"6"`, `*`, `"6", "7"`, `abc`,
  `"6a"`, `""` (two quote characters), `"1234567890"` (10 digits) → empty (never matches);
  `null`, empty, `"   "` → `PreconditionRequiredException`.
- Test: `EntityTagsTest.parseIfMatch_eachForm_should_returnVersionOrNeverMatchOrRefuse` (parameterised)
- To be proven by: a `@ParameterizedTest` with a `@CsvSource` row per form above, asserting the
  `OptionalInt` (or the thrown type) exactly.

**TS-102 — ETag is strong and quoted**
- Refs: FR-001, FR-010 · ADR-008 · Tier: unit
- **Given** versions 0, 1, 42 **When** `EntityTags.format(n)` **Then** `"0"`, `"1"`, `"42"`; never `W/`.
- Test: `EntityTagsTest.format_version_should_returnStrongQuotedTag`
- To be proven by: equality assertions; `SubmissionControllerTest` (TS-419) proves the controller
  passes it to `ResponseEntity.eTag` and the header reads `"1"` exactly.

**TS-103 — Missing `If-Match` is 428, not 400, and nothing is called**
- Refs: AC-011, AC-047 · FR-011, FR-038 · ADR-008 · Tier: IT
- **Given** H1 on 2026-12-01, `NOT_STARTED` **When** the CPR user PUTs B-MIN without `If-Match`
  **Then** 428, `code` `PRECONDITION_REQUIRED`, `application/problem+json`; 0 hearing requests,
  0 reference data requests, 0 `submission` rows.
- Test: `SaveDraftIT.saveDraft_ifMatchMissing_should_answer428AndCallNothing`
- To be proven by: status and problem assertions; `WIREMOCK.verify(exactly(0), …)` for both
  dependency paths; `SELECT count(*) FROM submission` = 0.

**TS-104 — Blank `If-Match` is 428**
- Refs: AC-011 · FR-011 · ADR-008 · Tier: IT
- **Given** `NOT_STARTED` **When** PUT with `If-Match:` empty, and with `If-Match: "   "` **Then** 428
  `PRECONDITION_REQUIRED`; 0 hearing requests.
- Test: `SaveDraftIT.saveDraft_ifMatchBlank_should_answer428`
- To be proven by: parameterised over the two header values; WireMock verify 0. (If the HTTP client
  used in the IT refuses an empty header value, the empty case is proven in
  `SubmissionControllerTest` with MockMvc instead; say so in the test.)

**TS-105 — Unusable `If-Match` values never match (409); bare digits are accepted**
- Refs: AC-013 · FR-012 · ADR-008 · Tier: IT
- **Given** H1 on 2026-12-01, `NOT_STARTED` **When** PUT B-MIN with `W/"0"`, `*`, `zero` **Then** each
  is 409 `DRAFT_CHANGED` whose JSON has **no** `updatedBy`/`updatedAt` keys, after exactly 1 hearing
  request; **and when** PUT with bare `0` **then** 200, `ETag: "1"`.
- Test: `SaveDraftIT.saveDraft_unusableIfMatch_should_answer409WithoutSaver` (parameterised) and
  `SaveDraftIT.saveDraft_bareDigitIfMatch_should_beAccepted`
- To be proven by: status, problem code, `JsonPath` absence checks, ETag header, one DRAFT row only
  after the bare-digit case.

**TS-106 — Exception to problem mapping**
- Refs: AC-047 · FR-038 · design §12 · Tier: unit
- **Given** each exception of design §12 **When** handled by `GlobalExceptionHandler` **Then** the
  status, `code` and model of the table (`CodedProblem`, `Problem`, `ConflictProblem`,
  `RulesProblem`), `Content-Type: application/problem+json`, `type` `about:blank`, `title` the
  reason phrase, a fixed `detail`; the exception's message never appears in the body.
- Test: `GlobalExceptionHandlerTest.handle_eachException_should_answerItsStatusCodeAndModel` (parameterised)
- To be proven by: one row per exception (including `MissingRequestHeaderException` for `If-Match`
  → 428 and for another header → 400; `MethodArgumentTypeMismatchException` → 400; dependency
  exceptions → 403/502/503), each exception built with a message containing `SYNTH-MESSAGE-MARKER`
  and the body asserted not to contain it.

**TS-107 — Unexpected exception is 500 `INTERNAL_ERROR` with no message or stack trace**
- Refs: AC-047 · FR-038 · Tier: unit + IT
- **Given** `SubmissionQueryService` throws `IllegalStateException("SYNTH-MESSAGE-MARKER")`
  **When** the CPR user loads H1 **Then** 500, `code` `INTERNAL_ERROR`, body without the marker and
  without `trace`/`exception` keys.
- Test: `GlobalExceptionHandlerTest.handle_unexpectedException_should_answer500WithoutDetail`;
  `GetSubmissionIT.getSubmission_unexpectedFailure_should_answer500InternalError`
- To be proven by: unit assertion on the built `ResponseEntity`; in the IT a `@MockitoSpyBean` on
  `SubmissionQueryService` with `doThrow`, then body assertions.

**TS-108 — Handler logs the exception class name, never its message**
- Refs: NFR-001 · design §12 · Tier: unit
- **Given** `HttpMessageNotReadableException` whose message quotes `SYNTH-TEXT-MARKER` **When**
  handled **Then** the log line holds the class name and the code, not the marker; a 500 logs the
  stack trace at ERROR, still without a binding exception's message.
- Test: `GlobalExceptionHandlerTest.handle_bindingException_should_logClassNameOnly`
- To be proven by: Logback `ListAppender` on the handler's logger; assert on formatted messages.

**TS-109 — `ConflictProblem` leaves absent saver details out**
- Refs: AC-048 · FR-039 · Tier: unit
- **Given** `DraftChangedException` without and with `updatedBy`/`updatedAt` **When** serialised
  **Then** the first JSON has neither key (not `null`); the second has both.
- Test: `GlobalExceptionHandlerTest.handle_draftChangedWithoutSaver_should_omitSaverFields`
- To be proven by: serialise the body with the application's `JsonMapper` and assert keys.

**TS-110 — `RulesProblem` lists every error, in order, with a fixed detail**
- Refs: AC-043 · FR-034 · Tier: unit
- **Given** `RulesFailedException` with three `RuleError`s **When** handled **Then** 422, `code`
  `RULES_FAILED`, `errors[]` in the order given, each with `code`, `field` when set, English
  `message`; `detail` is "The request breaks one or more business rules".
- Test: `GlobalExceptionHandlerTest.handle_rulesFailed_should_listAllErrorsInOrder`
- To be proven by: body assertions.

**TS-111 — Dependency exceptions map to their codes**
- Refs: AC-033, AC-034, AC-042 · FR-027, FR-033 · ADR-004 · Tier: unit
- **Given** `DependencyAccessDeniedException`, `DependencyFailedException(HEARING)`,
  `DependencyFailedException(REFERENCE_DATA)`, `DependencyUnavailableException(HEARING)`,
  `DependencyUnavailableException(REFERENCE_DATA)` **Then** 403 `DEPENDENCY_ACCESS_DENIED` (`Problem`,
  no hearing data), 502 `DEPENDENCY_FAILED` (both), 503 `HEARING_UNAVAILABLE`, 503
  `DEPENDENCY_UNAVAILABLE`.
- Test: `GlobalExceptionHandlerTest.handle_dependencyException_should_answerItsCode` (parameterised)
- To be proven by: status and code assertions.

**TS-112 — Authorisation unchanged: refused before any dependency or database**
- Refs: AC-049 · FR-040 · NFR-004 · Tier: IT
- **Given** H1 **When** the other user (`3333…`) GETs and PUTs **Then** 403 for both, 0 hearing and 0
  reference data requests, 0 rows; **when** no `CJSCPPUID` **then** 401; **when** the System user
  (`2222…`) GETs **then** 200 and PUTs B-MIN with `"0"` **then** 200 with `updatedBy` `2222…`.
- Test: `GetSubmissionIT.getSubmission_userWithoutPermission_should_answer403AndCallNothing`,
  `SaveDraftIT.saveDraft_userWithoutPermission_should_answer403AndCallNothing`,
  `GetSubmissionIT.getSubmission_noUser_should_answer401`,
  `SaveDraftIT.saveDraft_systemUser_should_save`
- To be proven by: status assertions, WireMock verify 0, row counts.

### Story 2 — Persistence
**Jira: [CRA-496](https://hmcts.atlassian.net/browse/CRA-496) (Story 2)**

**TS-201 — Entities validate against `V1001`**
- Refs: AC-046 · FR-037 · NFR-006 · Tier: IT
- **Given** `ddl-auto: validate` **When** the context starts **Then** it starts (enums
  `NAMED_ENUM`, `jsonb`, `TIME`, `uuid`, `timestamptz`, `SubmissionEmail` `@EmbeddedId` all accepted).
- Test: `SubmissionRepositoryIT.context_entitiesAgainstV1001_should_start`
- To be proven by: the context loading (a `SchemaManagementException` fails every IT); the test
  itself asserts the `submission` and `submission_email` repository beans are present.

**TS-202 — `content` round-trips exactly and holds no names or URNs**
- Refs: AC-046, AC-023 · FR-037, FR-019 · ADR-006, ADR-001 · Tier: IT
- **Given** a `SubmissionContent` with `schemaVersion` 1, two cases out of ID order, an application,
  `announcedTime` `"9:5"` **When** persisted, the persistence context cleared, and read back **Then**
  it equals the original; `content::text` read with `JdbcTemplate` has `schemaVersion` 1, no
  `caseUrn`, `name`, `changeType` or `previousText` keys, `announcedTime` `"9:5"`, arrays in order.
- Test: `SubmissionRepositoryIT.persist_content_should_roundTripExactly`
- To be proven by: record equality after `em.clear()`; JSON-path assertions on the raw jsonb.
  **Spike first** (design §21 step 3, risk 2): which `FormatMapper` Hibernate uses under Boot 4.

**TS-203 — A first save persists `row_version` 1 (persist, not merge)**
- Refs: AC-010 · FR-013 · ADR-010 · Tier: unit + IT
- **Given** a new `Submission` with `rowVersion` 1 **When** `SubmissionWriter` saves it for a
  `NOT_STARTED` day **Then** the stored `row_version` is 1 (not 0, not 2) and no
  `StaleObjectStateException` occurs; `Submission.isNew()` is `true` before persist and `false` for
  an entity loaded from the database.
- Test: `SubmissionTest.isNew_newAndLoaded_should_reportPersistState`;
  `SubmissionRepositoryIT.writerFirstSave_newDraft_should_storeRowVersionOne`
- To be proven by: `JdbcTemplate` read of `row_version`; the unit test on the transient flag. A merge
  of a never-stored entity with a non-null version fails under Hibernate 6+, so success is the
  proof that persist was used.

**TS-204 — A later save bumps `row_version` by one and keeps the identity columns**
- Refs: AC-018 · FR-015 · ADR-010 · Tier: IT
- **Given** a DRAFT row at `row_version` 1 **When** the writer saves new values with expected
  version 1 **Then** `row_version` 2; `id`, `submission_id`, `hearing_id`, `hearing_day`,
  `based_on_id` unchanged; `content`, `priority`, `announced_time`, `reason_for_use`,
  `reason_for_use_text`, `court_centre_id`, `court_room_id`, `updated_by`, `updated_at` replaced.
- Test: `SubmissionRepositoryIT.writerUpdate_expectedVersion_should_bumpRowVersionAndKeepIdentity`
- To be proven by: `support/SubmissionRows` snapshots before and after, compared column by column.

**TS-205 — A concurrent update loses with 409 and the winner's details**
- Refs: AC-014 · FR-012 · ADR-010 · Tier: IT
- **Given** a DRAFT at version 1 **When** two transactions load it, the first commits as user U2,
  the second flushes **Then** the second raises `ObjectOptimisticLockingFailureException`, which
  the writer/service turns into `DraftChangedException` carrying U2 and the winner's `updated_at`
  (read again outside the failed transaction).
- Test: `SubmissionRepositoryIT.writerUpdate_versionMovedOn_should_throwDraftChangedWithWinner`
- To be proven by: two `TransactionTemplate`s driven step by step on one thread pair with a
  `CountDownLatch`; assert exception type and fields.

**TS-206 — One draft per hearing day: the second insert is 409, other constraints are 500**
- Refs: AC-017 · FR-014 · ADR-010 · Tier: IT
- **Given** a DRAFT for (H1, 2026-12-01) **When** the writer persists a second new DRAFT for the same
  day **Then** `DataIntegrityViolationException` naming `ux_sub_one_draft_per_hearing_day` becomes
  `DraftChangedException` with the existing row's saver; **when** a different constraint fails
  (a row breaking `chk_sub_status_version`) **then** the exception is rethrown (500).
- Test: `SubmissionRepositoryIT.writerFirstSave_draftAlreadyExists_should_throwDraftChanged`;
  `SubmissionRepositoryIT.writer_otherConstraintViolation_should_rethrow`
- To be proven by: exception type assertions; one DRAFT row remains.

**TS-207 — One draft per submission (dormant)**
- Refs: FR-016 · ADR-010 · Tier: IT
- **Given** a DRAFT with `submission_id` X **When** a second DRAFT for X is persisted **Then**
  `ux_sub_one_draft_per_submission` → `DraftChangedException`.
- Test: `SubmissionRepositoryIT.writerFirstSaveAfterSubmit_draftAlreadyExists_should_throwDraftChanged`
- To be proven by: as TS-206.

**TS-208 — `SUBMITTED` rows are never loaded for update**
- Refs: AC-021 · FR-017 · ADR-010 · Tier: IT
- **Given** only a `SUBMITTED` row for (H1, 2026-12-01) **When** the repository looks up the day's
  draft **Then** nothing is found; **and when** the writer is asked to update with that row's
  `row_version` **then** it throws `DraftChangedException` and the row is unchanged.
- Test: `SubmissionRepositoryIT.findDraft_onlySubmittedRow_should_findNothingAndChangeNothing`
- To be proven by: `Optional.empty()`; row snapshot equality.

**TS-209 — Read queries for the dormant states**
- Refs: AC-004, AC-005 · FR-004, FR-005 · Tier: IT
- **Given** seeded versions 1 and 2 and a `submission_email` row for version 2 **When** queried
  **Then** the latest `SUBMITTED` is version 2; `findSubmissionVersionById(v2.id)` is 2;
  `SubmissionEmailRepository.findById(new SubmissionEmailId(X, 2))` maps every column.
- Test: `SubmissionRepositoryIT.queries_seededVersions_should_findLatestAndEmail`
- To be proven by: field assertions.

**TS-210 — `updated_at` is truncated to microseconds**
- Refs: AC-019 · design §5.1 · Tier: IT
- **Given** a fixed `Clock` at an instant with nanoseconds (`…T10:00:00.123456789Z`) **When** a draft
  is written and read back **Then** the stored and read `updated_at` equal the value the writer
  returned (`…T10:00:00.123456Z`).
- Test: `SubmissionRepositoryIT.writerSave_clockWithNanos_should_storeMicrosecondsReturned`
- To be proven by: equality of the writer's returned `Instant` and the reloaded one; the IT
  overrides the `Clock` bean with a `@TestConfiguration`.

**TS-211 — Content records print IDs only**
- Refs: NFR-001 · design §4, §17 · Tier: unit
- **Given** content records with `SYNTH-TEXT-…`, `SYNTH-TITLE-…`, `SYNTH-WORDING-…` **When**
  `toString()` **Then** IDs appear and none of the markers do.
- Test: `SubmissionContentTest.toString_contentWithText_should_printIdsOnly`
- To be proven by: string assertions on each record type.

**TS-212 — `DayState` derives status and current version**
- Refs: FR-002, FR-003, FR-004, FR-012 · Tier: unit
- **Given** none / DRAFT rv 3 / SUBMITTED rv 6 only / DRAFT rv 7 + SUBMITTED rv 6 **Then** status
  `NOT_STARTED`/`DRAFT`/`SUBMITTED`/`DRAFT`, `currentVersion()` 0/3/6/7.
- Test: `DayStateTest.status_eachCombination_should_deriveStatusAndVersion` (parameterised)
- To be proven by: assertions per row.

### Story 3 — Hearing client and the hearing check
**Jira: [CRA-497](https://hmcts.atlassian.net/browse/CRA-497) (Story 3A), [CRA-498](https://hmcts.atlassian.net/browse/CRA-498) (Story 3B)**

#### Fixture for Stories 3A and 3B

These tests use `hearing-magistrates.json`, the SIT sample with synthetic personal values (§2.3),
through `support/HearingFixture`: H1 sitting on 2026-08-13 (`DAY`); case 1 with one defendant
whose `id` differs from its master defendant M1 (`CASE_1`, `CASE_1_DEFENDANT`, `CASE_1_OFFENCE`);
case 2 with defendants A and B (`CASE_2`, `CASE_2_DEFENDANT_A`/`_B` and an offence each); case 3
whose defendant is M1 itself (`CASE_3`, `CASE_3_DEFENDANT`, `CASE_3_OFFENCE`); the breach
application (`BREACH_APPLICATION`: subject M1, linked cases 1 and 3, cloned offence
`CASE_3_OFFENCE` in `courtOrder`) and `OTHER_APPLICATION` (subject case 2's defendant B, linked
case 2, no cloned offences). `UNKNOWN` stands for any ID in no hearing. Trees carry `SYNTH-` text in
every text field.

#### Client tier (`HearingClientImplTest`, WireMock, no Spring context)

The client is built as `ClientsConfig` builds it (`RestClientFactory`, pooled HttpClient 5, retries
off) with the WireMock base URL, connect and read 500 ms.

**TS-301 — Request shape: path, vendor `Accept`, caller's `CJSCPPUID`, one request**
- Refs: AC-024 · FR-020 · NFR-004 · ADR-011 · Tier: client
- **Given** the H1 body **When** `getHearing(H1, 1111…)` **Then** exactly one `GET
  /hearing-query-api/query/api/rest/hearing/hearings/H1` with `Accept:
  application/vnd.hearing.get.hearing+json`, `CJSCPPUID: 1111…` and no correlation header.
- Test: `HearingClientImplTest.read_found_should_callOnceAsTheUserAndReturnTheSnapshot`
- To be proven by: `verify(exactly(1), getRequestedFor(urlPathEqualTo(…)).withHeader(…))`.

**TS-302 — A found hearing maps; unknown fields are ignored**
- Refs: FR-021 · ADR-012 · Tier: client
- **Given** the full H1 body (every field of the SIT answer, almost all unmapped) **When** fetched
  **Then** `Optional.of(snapshot)` for H1 with its three cases.
- Test: `HearingClientImplTest.read_found_should_callOnceAsTheUserAndReturnTheSnapshot`
- To be proven by: snapshot assertions (the mapping itself in TS-310 to TS-314).

**TS-303 — Not found: `{}` and 404 are empty**
- Refs: AC-016, AC-050 · FR-027 · ADR-004 · Tier: client
- **Given** 200 `{}`, and 404 **When** fetched **Then** `Optional.empty()` for both.
- Test: `HearingClientImplTest.read_noHearingInTheAnswer_should_beNotFound`;
  `HearingClientImplTest.read_404_should_beNotFound`
- To be proven by: `isEmpty()` assertions.

**TS-304 — 403 is access denied, revealing nothing**
- Refs: AC-033 · FR-027 · ADR-004 · Tier: client
- **Given** 403 with a body containing a marker **When** fetched **Then**
  `DependencyAccessDeniedException(HEARING)` with no cause.
- Test: `HearingClientImplTest.read_403_should_throwAccessDenied`
- To be proven by: `assertThatThrownBy` with type, `hasNoCause()` and dependency checks.

**TS-305 — Timeout and connection refused are "unavailable", after one request**
- Refs: AC-034, AC-024 · FR-020, FR-027 · NFR-003 · ADR-004, ADR-011 · Tier: client
- **Given** a response delayed 2,000 ms (read timeout 500 ms), and a port nothing listens on **When**
  fetched **Then** `DependencyUnavailableException(HEARING)`; WireMock received exactly 1 request
  (delay case).
- Test: `HearingClientImplTest.read_slowAnswer_should_throwUnavailable`;
  `HearingClientImplTest.read_nothingListening_should_throwUnavailable`
- To be proven by: exception type, `verify(exactly(1), …)`.

**TS-306 — I/O failures are not retried (HttpClient 5 automatic retries off)**
- Refs: AC-024 · FR-020 · ADR-011 · Tier: client
- **Given** `"fault": "EMPTY_RESPONSE"` **When** fetched **Then**
  `DependencyUnavailableException(HEARING)` and **exactly 1** request reached WireMock.
- Test: `HearingClientImplTest.read_connectionDropped_should_throwUnavailableWithoutRetry`
- To be proven by: `verify(exactly(1), …)`. With HttpClient 5's default retry strategy an
  `EMPTY_RESPONSE` on a GET is retried, so this test fails if `disableAutomaticRetries()` is lost.

**TS-307 — Errors and unusable answers are "failed", after one request**
- Refs: AC-034 · FR-027 · ADR-004, ADR-011 · Tier: client
- **Given** 401, 400, 500, 503; body `not json`; a `hearing` without `id` **When** fetched **Then**
  `DependencyFailedException(HEARING)`; exactly 1 request for each status.
- Test: `HearingClientImplTest.read_otherErrorStatus_should_throwFailedOnceWithoutRetry`;
  `HearingClientImplTest.read_unparseableBody_should_throwFailed`;
  `HearingClientImplTest.read_hearingWithoutId_should_throwFailed`
- To be proven by: exception type; `verify(exactly(1), …)` per status.

**TS-308 — Correlation ID is propagated, sanitised, never generated**
- Refs: design §4 (`CorrelationIdInterceptor`) · ADR-011 · Tier: client (+ IT in Stories 4 and 5)
- **Given** an inbound `CPPCLIENTCORRELATIONID` `corr-1.2:3` **When** the client calls hearing
  **Then** the outbound request carries the same value; **given** an unsafe value (with a space and
  a line break) **then** no header is sent; **given** none **then** none is sent (TS-301).
- Test: `HearingClientImplTest.read_inboundCorrelationId_should_beCopied`;
  `HearingClientImplTest.read_unsafeInboundCorrelationId_should_notBeCopied`; later
  `GetSubmissionIT.getSubmission_withCorrelationId_should_propagateItToHearing` and
  `SaveDraftIT.saveDraft_withCorrelationId_should_propagateItToBothDependencies`
- To be proven by: `withHeader(…, equalTo(…))` and `absent()` on the WireMock request.

**TS-309 — Hearing failures are logged without the body**
- Refs: NFR-001 · design §6.4 · Tier: client
- **Given** 500 with body `SYNTH-HEARING-ERROR-BODY` **When** fetched **Then** one WARN line with the
  hearing ID, outcome and status, without the marker.
- Test: `HearingClientImplTest.read_errorWithBody_should_logStatusButNotTheBody`
- To be proven by: Logback `ListAppender` on the client's logger.

#### Mapper (`HearingDtoMapperTest`, unit)

**TS-310 — Magistrates' from `jurisdictionType`**
- Refs: AC-015 · FR-013 · ADR-007 · Tier: unit
- **Given** the sample (`MAGISTRATES`), `CROWN`, absent **Then** `magistrates` true, false, false.
- Test: `HearingDtoMapperTest.map_sampleHearing_should_holdItsIdsAndDay`;
  `HearingDtoMapperTest.map_otherJurisdictionOrNone_should_notBeMagistrates`
- To be proven by: boolean assertions.

**TS-311 — Sitting days: not cancelled, as Europe/London dates**
- Refs: AC-009 · FR-021 · ADR-004 · Tier: unit
- **Given** `sittingDay` `2026-06-30T23:30:00Z` (BST) → **then** 2026-07-01, not 2026-06-30; the
  sample's `2026-08-13T09:00:00.000Z` → 2026-08-13; `isCancelled: true` → excluded; `isCancelled`
  absent → sitting; no `sittingDay` → skipped.
- Test: `HearingDtoMapperTest.map_sittingAfterMidnightInSummerTime_should_beTheLondonDate`;
  `HearingDtoMapperTest.map_cancelledOrUndatedDay_should_notSit`;
  `HearingDtoMapperTest.map_sampleHearing_should_holdItsIdsAndDay`
- To be proven by: `sittingDays` key assertions. The IT counterpart is TS-412's BST row.

**TS-312 — Court centre and room: the day's entry, else the hearing's**
- Refs: AC-010 · FR-013 · ADR-005 · Tier: unit
- **Given** the sample (both on the day) → those; a day with neither → `courtCentre.id`/`.roomId`;
  no centre or room anywhere → `null` (missing, never invented).
- Test: `HearingDtoMapperTest.map_sampleHearing_should_holdItsIdsAndDay`;
  `HearingDtoMapperTest.map_dayWithoutCentreOrRoom_should_fallBackToTheHearings`
- To be proven by: `DayLocation` equality.

**TS-313 — URNs and display names** *(moved to Story 4, CRA-499, which first displays them)*
- Refs: AC-031 · FR-025 · ADR-006 (decision 8) · Tier: unit
- **Given** a case with `caseURN`, one with `prosecutionAuthorityReference` only, a person and an
  organisation defendant **Then** the URN rule and `displayName` (upper-cased last name, `Locale.UK`)
  of design §6.3, from synthetic values.
- Test: `HearingDtoMapperTest.map_casesAndDefendants_should_deriveUrnAndDisplayName` (Story 4)
- To be proven by: equality assertions.

**TS-314 — Keys: case defendant `id`, subject master defendant, linked cases and cloned offences from both locations**
- Refs: AC-025, AC-028 · FR-021 · ADR-006 (decisions 1, 5) · Tier: unit
- **Given** the sample **Then** defendants are keyed by `defendants[].id` (case 1's defendant, not
  M1) and carry their `masterDefendantId`; the breach's subject is M1 (from
  `subject.masterDefendant.masterDefendantId`, never `subject.id`), its linked cases {case 1, case 3}
  and cloned offences {case 3's offence} (from `courtApplicationCases` and `courtOrder`); the other
  application's linked cases {case 2} and no cloned offences. Missing lists read as empty and entries
  without an ID are skipped.
- Test: `HearingDtoMapperTest.map_sampleHearing_should_holdItsIdsAndDay`;
  `HearingDtoMapperTest.map_breachApplication_should_takeLinkedCasesAndClonedOffencesFromTheOrder`;
  `HearingDtoMapperTest.map_missingListsAndIds_should_readAsEmptyAndSkipEntries`
- To be proven by: snapshot view assertions.

**TS-315 — Name-holding DTOs print no names** *(moved to Story 4 with TS-313: no DTO holds a name until then)*
- Refs: NFR-001 · Tier: unit
- Test: `HearingDtoMapperTest.print_nameHoldingDtos_should_printNoNames` (Story 4)

#### The check (`HearingCheckServiceTest`, unit, client mocked to return the sample's snapshot)

**TS-320 — Everything in the hearing: unchanged, no removals**
- Refs: FR-021, FR-019 · ADR-006 · Tier: unit
- **Given** all three cases with their offences, the breach with its cloned offence and the other
  application **Then** the output equals the input (order included), `removals` is empty and the
  check makes no hearing call.
- Test: `HearingCheckServiceTest.check_treeAsInHearing_should_keepEverything`
- To be proven by: record equality.

**TS-321 — A case not in the hearing is removed with everything under it, and its applications**
- Refs: AC-007, AC-027 · FR-022 · ADR-006 (decision 2) · Tier: unit
- **Given** a case `UNKNOWN` beside case 2 **Then** it is removed with its defendants and offences
  (`CASE`); **given** the breach whose linked case 3 is not in the tree **then** it is removed.
- Test: `HearingCheckServiceTest.check_caseNotInHearing_should_removeItWithEverythingUnderIt`;
  `HearingCheckServiceTest.check_applicationLinkedToACaseNotInTheTree_should_beRemoved`
- To be proven by: tree and removals assertions.

**TS-322 — Defendants are matched by the case's defendant ID, not the master defendant ID**
- Refs: AC-025 · FR-021 · ADR-006 · Tier: unit
- **Given** case 2 holding case 3's defendant (on another case in the hearing), and case 1 holding a
  defendant sent by its master defendant ID M1 **Then** both are removed (`DEFENDANT`); the rest stay.
- Test: `HearingCheckServiceTest.check_defendantOnlyOnAnotherCase_should_beRemovedFromThisCase`;
  `HearingCheckServiceTest.check_defendantSentByItsMasterDefendantId_should_beRemoved`
- To be proven by: tree assertions.

**TS-323 — An offence not under its defendant is removed; the rest keep their order**
- Refs: AC-026, AC-023 · FR-021, FR-019 · Tier: unit
- **Given** case 2's defendant A with [its offence, `UNKNOWN`, defendant B's offence] **Then** [its
  offence]; two `OFFENCE` removals.
- Test: `HearingCheckServiceTest.check_offenceNoLongerUnderItsDefendant_should_beRemovedAndTheRestKeptInOrder`
- To be proven by: list equality.

**TS-324 — A selected defendant left with no offences is unselected; an unselected one is kept as sent**
- Refs: FR-022 · ADR-006 (decision 3) · Tier: unit
- **Given** case 2 with A selected [its offence] and B selected [`UNKNOWN`] **Then** B `selected:
  false`, `offences: []`; removals `OFFENCE`, `DEFENDANT_UNSELECTED`; case 2 kept. **Given** B sent
  unselected beside a selected A **then** the case is unchanged.
- Test: `HearingCheckServiceTest.check_selectedDefendantLeftWithoutOffences_should_beUnselected`;
  `HearingCheckServiceTest.check_unselectedDefendantBesideASelectedOne_should_beKeptAsSent`
- To be proven by: tree assertions.

**TS-325 — A case left with no selected defendant is removed**
- Refs: FR-022 · ADR-006 (decision 4) · Tier: unit
- **Given** case 1 whose only defendant loses its only offence, and case 2 with only an unselected
  defendant **Then** both cases are removed (`CASE` × 2); case 3 stays.
- Test: `HearingCheckServiceTest.check_caseLeftWithoutSelectedDefendant_should_beRemoved`
- To be proven by: tree and removals assertions.

**TS-326 — Application subject must be the hearing's subject and a kept selected defendant**
- Refs: AC-028 · FR-021, FR-023 · ADR-006 (decision 5) · Tier: unit
- **Given** (a) the breach (subject M1) with neither case 1 nor case 3 in the tree, so M1 is not a
  selected defendant; (b) the breach sent with case 2's defendant A as subject **Then** the breach and
  its cloned offences are removed in each case; the other application stays.
- Test: `HearingCheckServiceTest.check_applicationSubjectNotSelected_should_beRemovedWithItsOffences`;
  `HearingCheckServiceTest.check_applicationSubjectNotTheHearings_should_beRemoved`
- To be proven by: tree assertions.

**TS-327 — Linked cases must all be kept cases the hearing links**
- Refs: AC-029 · FR-023 · ADR-006 (decision 5), OQ-025 · Tier: unit
- **Given** the breach linked to [case 1, case 3] with case 3 not in the tree; the other application
  linked to [case 2, case 1] (case 1 kept but not linked to it in the hearing) **Then** each is
  removed.
- Test: `HearingCheckServiceTest.check_applicationLinkedToACaseNotInTheTree_should_beRemoved`;
  `HearingCheckServiceTest.check_applicationLinkedToACaseTheHearingDoesNotLink_should_beRemoved`
- To be proven by: tree assertions.

**TS-328 — An application not in the hearing is removed with its cloned offences**
- Refs: FR-021 · Tier: unit
- **Given** an application `UNKNOWN` (subject M1, linked [case 1]) **Then** removed (`APPLICATION`).
- Test: `HearingCheckServiceTest.check_applicationNotInHearing_should_beRemoved`
- To be proven by: tree assertions.

**TS-329 — Cloned offences are checked by ID; the application survives with none**
- Refs: FR-021 · ADR-006 (decision 1) · Tier: unit
- **Given** the breach with [`UNKNOWN`, case 3's offence] **Then** [case 3's offence], one
  `CLONED_OFFENCE` removal; **given** the breach with only [`UNKNOWN`] **then** it is kept with
  `offences: []`.
- Test: `HearingCheckServiceTest.check_clonedOffenceNotInHearing_should_beRemovedAndTheApplicationKept`;
  `HearingCheckServiceTest.check_applicationLeftWithoutClonedOffences_should_beKept`
- To be proven by: tree assertions.

**TS-330 — The same offence ID under a case defendant and as a cloned offence: both kept**
- Refs: AC7 (story) · FR-021 · ADR-006 (consequence "per scope") · Tier: unit
- **Given** case 3's offence under case 3's defendant and as the breach's cloned offence **Then** both
  are kept, each in its own scope; no uniqueness rule.
- Test: `HearingCheckServiceTest.check_sameOffenceUnderDefendantAndApplication_should_beKeptInBoth`
- To be proven by: tree assertions on both locations.

**TS-331 — An empty tree after filtering is returned, not refused**
- Refs: FR-022 · ADR-006 (decision 6) · Tier: unit
- **Given** only an unknown case, and a tree with no lists at all **Then** `cases: []`,
  `applications: []` (schema version and announced time kept), no exception.
- Test: `HearingCheckServiceTest.check_everythingRemovedOrEmptyTree_should_returnAnEmptyTree`
- To be proven by: record equality.

**TS-332 — The check never adds items; hearing not found is not "everything removed"**
- Refs: FR-022 · ADR-006 (decision 7), ADR-012, ADR-004 · Tier: unit
- **Given** case 2 with defendant A and one offence only **Then** the output equals the input
  (nothing of the hearing added); **given** the client returns empty **then** `hearing(…)` returns empty
  and no check runs (the caller answers 502 or 422); found, it returns the client's snapshot.
- Test: `HearingCheckServiceTest.check_subsetOfHearing_should_addNothing`;
  `HearingCheckServiceTest.read_hearingNotFound_should_returnEmpty`;
  `HearingCheckServiceTest.read_hearingFound_should_returnTheClientsSnapshot`
- To be proven by: record equality; `isEmpty()`.

**TS-333 — Order is kept through removals**
- Refs: AC-023 · FR-019 · Tier: unit
- **Given** cases [case 3, `UNKNOWN`, case 2, case 1] and applications [other, breach] **Then**
  [case 3, case 2, case 1] and [other, breach].
- Test: `HearingCheckServiceTest.check_removals_should_keepTheOrderOfWhatIsLeft`
- To be proven by: list equality.

**TS-334 — Each removal is logged by kind and ID, with no text, names or URNs, and counted**
- Refs: AC-030 · FR-024 · NFR-001 · Tier: unit
- **Given** an offence `UNKNOWN` under case 2's defendant A, operation `SAVE` **Then** one INFO line
  `Hearing check removed kind=OFFENCE itemId=… reason=not_in_hearing hearingId=H1 hearingDay=… operation=SAVE`
  and one summary line with the counts; no `SYNTH-` marker in any line; the counter
  `unstructured_drafts.hearing_check.removals{kind=OFFENCE, operation=SAVE}` is 1.
- Test: `HearingCheckServiceTest.check_removal_should_logIdsOnlyAndCountByKindAndOperation`
- To be proven by: Logback `ListAppender`; `SimpleMeterRegistry`.

#### Integration (`HearingCheckIT`, Spring Boot + Testcontainers + WireMock `docker/wiremock`)

**TS-335 — The check as the application wires it, on the SIT-shaped stub**
- Refs: AC-024, AC-026, AC-027 · FR-020 to FR-022 · ADR-011 · Tier: IT
- **Given** the application context (`application-clients.yml`, `ClientsConfig`, the pooled HTTP
  stack) pointed at WireMock with `hearing-magistrates.json`, and a tree with case 1 (its offence and
  `UNKNOWN`), an unknown case, case 3 and the breach **When** `hearing(H1, 1111…)` then `check(snapshot, 2026-08-13, tree, SAVE)`
  **Then** the unknown offence and case are removed, the rest (the breach included) kept; the hearing
  is Magistrates' and sits on 2026-08-13 with its court centre and room; exactly one request with
  `CJSCPPUID: 1111…` and the vendor `Accept`.
- Test: `HearingCheckIT.check_draftAgainstTheSampleHearing_should_keepWhatTheHearingHoldsAndRemoveTheRest`
- To be proven by: record equality, snapshot assertions, `verify(exactly(1), …)`.

### Story 4 — Load (`getSubmission`)
**Jira: [CRA-499](https://hmcts.atlassian.net/browse/CRA-499) (Story 4)**

**Implemented (CRA-499, 2026-12-24).** The load was built with the least code the existing blocks
allow: one MapStruct mapper, `services/mapper/SubmissionStateMapper` (CDKS style: field-for-field
mappings generated, the rest default methods), stands in for the planned
`SubmissionStateAssembler`, `DraftMapper` and `VersionSummaryMapper`. The scenarios below are
proven by these tests (the `Test:` lines further down are the original plan):

| Scenario | Test |
|---|---|
| TS-401 | `GetSubmissionIT.load_nothingSaved_should_answerNotStartedWithEtag0AndOneHearingCall` |
| TS-402 | `GetSubmissionIT.load_draftOnlyForAnotherDayOrHearing_should_answerNotStarted` |
| TS-403, TS-404, TS-405, TS-417, TS-418 | `GetSubmissionIT.load_draftWithItemsTheHearingNoLongerHolds_should_leaveThemOutAddNamesAndWriteNothing`; `HearingDtoMapperTest.map_casesAndDefendants_should_deriveUrnAndDisplayName`; `SubmissionStateMapperTest.defendant_theHearingDoesNotName_should_haveNoName` |
| TS-406, TS-407 | `GetSubmissionIT.load_dayTheHearingDoesNotSit_should_answer200ReadOnly`; `SubmissionStateMapperTest.rules_eachState_should_followDesignTable` (not sitting rows) |
| TS-408 | `GetSubmissionIT.load_hearingNotFound_should_answer502WithoutTheStoredTree`; `SubmissionServiceTest.load_hearingNotFound_should_throwFailedBeforeReadingTheDatabase` |
| TS-409 | `GetSubmissionIT.load_hearingRefusesTheUser_should_answer403` |
| TS-410 | `GetSubmissionIT.load_hearingFails_should_answer502`; timeout, I/O and unparseable at the client tier (TS-305 to TS-307) |
| TS-411, TS-412 | `SubmissionStateMapperTest.rules_eachState_should_followDesignTable`, `rules_treeWithoutLists_should_beEmpty` (BST date mapping: TS-311) |
| TS-413 | `SubmissionStateMapperTest.version_sent_should_carrySentAtOnly`, `version_failed_should_carryFailedAtOnly`, `version_withoutEmailRow_should_haveNoNotificationStatus` |
| TS-414 | `GetSubmissionIT.load_submittedVersionWithFailedEmail_should_answerSubmittedWithLatestVersion` |
| TS-415 | `GetSubmissionIT.load_draftBasedOnVersionWhoseEmailFailed_should_showBasedOnAndFailedLatestVersion` |
| TS-416 | `StubControllersIT.callSubmissionOperation_malformedPath_should_answer400InvalidRequest` |
| TS-419 | `StubControllersIT.loadSubmission_by_each_user_should_answer_200_when_admitted_and_403_otherwise` |
| order of calls (T-4-3) | `SubmissionServiceTest.load_draftStored_should_readHearingThenDayThenCheckTheStoredTree`, `load_nothingStored_should_mapAnEmptyTreeWithoutChecking` |


**TS-401 — A new day loads `NOT_STARTED` with ETag `"0"`**
- Refs: AC-001, AC-006, AC-008, AC-048, AC-024 · FR-001, FR-002, FR-006, FR-008, FR-039 · NFR-002 · ADR-002 · Tier: IT
- **Given** no rows for (H1, 2026-12-01) **When** the CPR user GETs **Then** 200, `ETag: "0"`,
  `submissionStatus` `NOT_STARTED`, `draft` exactly `{draftVersion 0, hasUnsubmittedChanges false,
  cases [], applications []}`; no `submissionId`, `latestVersion`, `basedOnVersion`, `updatedBy`,
  `updatedAt`, `reasonForUse`, `priority`, `announcedTime` keys; `rules` `{canEdit true, canUpdate
  false, canSubmit false}`; 1 hearing request with `CJSCPPUID: 1111…`; 0 reference data requests;
  0 rows written.
- Test: `GetSubmissionIT.getSubmission_newDay_should_answerNotStartedWithEtagZero`
- To be proven by: status, header, `JsonPath` value and key-absence assertions, WireMock verify,
  row count.

**TS-402 — Nothing is carried over from another day or another hearing**
- Refs: AC-002 · FR-002 · story AC5 · Tier: IT
- **Given** a DRAFT saved (through the API) for (H1, 2026-12-01) **When** loading (H1, 2026-12-02) and
  (`…000a`, 2026-12-01) **Then** both are `NOT_STARTED` exactly as TS-401 (the no-room hearing loads:
  the room is only needed to save).
- Test: `GetSubmissionIT.getSubmission_otherDayOrOtherHearing_should_answerNotStarted`
- To be proven by: as TS-401 for both requests.

**TS-403 — A saved draft loads as `DRAFT` with its stored values**
- Refs: AC-003, AC-006, AC-008 · FR-003, FR-006, FR-008 · ADR-002 · Tier: IT
- **Given** a seeded DRAFT for (H1, 2026-12-01): `row_version` 3, no `based_on_id`, `updated_by` U2,
  `updated_at` T, `reason_for_use` `VALID_CODE`, `priority` `NON_URGENT`, `content` = B-FULL's tree with
  `announcedTime` `"10:45"` **When** loaded **Then** `ETag: "3"`, `DRAFT`, `draftVersion` 3, no
  `basedOnVersion`, `hasUnsubmittedChanges` true, `updatedBy` U2, `updatedAt` T, `submissionId` = the
  row's, the stored reason, priority, time and tree; `rules` `{true, false, true}`; no `latestVersion`.
- Test: `GetSubmissionIT.getSubmission_draftRow_should_answerDraftWithStoredValues`
- To be proven by: field assertions; 0 reference data requests.

**TS-404 — Load filters without writing**
- Refs: AC-007 · FR-007 · ADR-006 · Tier: IT
- **Given** a seeded DRAFT whose content also has C9 and an application linked to C9 **When** loaded
  **Then** neither appears; the row's `content::text`, `row_version` and `updated_at` are byte-for-byte
  unchanged afterwards; a removal line with `operation=LOAD` is logged.
- Test: `GetSubmissionIT.getSubmission_storedItemNoLongerInHearing_should_leaveItOutWithoutWriting`
- To be proven by: response assertions; `support/SubmissionRows` snapshots before and after;
  `OutputCaptureExtension`.

**TS-405 — URNs and names come from the hearing on load**
- Refs: AC-031 · FR-025 · ADR-006 (decision 8) · Tier: IT
- **Given** TS-403's row (content has no URN or name) **When** loaded **Then** C1 `caseUrn`
  `TESTURN0001`, C2 `TESTPAR0002`, D1 and D3 `name` `Alexa SYNTHETICA`, D2 `Synthetic Widgets Ltd`.
- Test: `GetSubmissionIT.getSubmission_draftRow_should_fillUrnsAndNamesFromHearing`
- To be proven by: `JsonPath` assertions.

**TS-406 — Day no longer sitting, saved draft: 200, filtered, all rules false**
- Refs: AC-009 · FR-009 · ADR-004 (i), ADR-002 · Tier: IT
- **Given** a seeded DRAFT for (`…0003`, 2026-12-01) and that day `isCancelled` **When** loaded **Then**
  200 `DRAFT` with the stored tree filtered against `…0003`, `rules` all `false`, no row written.
- Test: `GetSubmissionIT.getSubmission_dayCancelledWithDraft_should_answerReadOnlyDraft`
- To be proven by: rules assertions; row snapshot equality.

**TS-407 — Day not sitting, nothing saved: 200 `NOT_STARTED`, all rules false**
- Refs: FR-009 · ADR-004 (i), ADR-002 · Tier: IT
- **Given** `…0003` **When** loading 2026-12-01 (cancelled) and 2026-12-03 (absent) **Then** 200
  `NOT_STARTED`, `rules` all `false`.
- Test: `GetSubmissionIT.getSubmission_dayNotSittingNotStarted_should_answerNotStartedAllRulesFalse` (parameterised)
- To be proven by: rules assertions.

**TS-408 — Hearing not found on load: 502, nothing returned, nothing written**
- Refs: AC-050 · FR-009, FR-027 · ADR-004 (ii) · Tier: IT
- **Given** a seeded DRAFT for (`…0004`, 2026-12-01) (`{}`) and for (`…0009`, 2026-12-01) (404) **When**
  loaded **Then** 502 `DEPENDENCY_FAILED`; the body has no `draft`, `updatedBy`, `submissionId` or
  tree content; rows unchanged.
- Test: `GetSubmissionIT.getSubmission_hearingNotFound_should_answer502WithoutDraft` (parameterised)
- To be proven by: status, code, body-key absence, row snapshot equality.

**TS-409 — Hearing refuses the user: 403, no hearing or draft data**
- Refs: AC-033 · FR-027 · NFR-004 · ADR-004 · Tier: IT
- **Given** a seeded DRAFT for (`…0005`, 2026-12-01) **When** loaded **Then** 403
  `DEPENDENCY_ACCESS_DENIED`; body is a `Problem` with only `type`, `title`, `status`, `code`,
  `detail`.
- Test: `GetSubmissionIT.getSubmission_hearingForbidden_should_answer403RevealingNothing`
- To be proven by: exact key set of the body.

**TS-410 — Hearing timeout, I/O failure, error and unparseable answer on load**
- Refs: AC-034, AC-024 · FR-020, FR-027 · NFR-003 · ADR-004, ADR-011 · Tier: IT
- **Given** `…0006` (7 s delay; IT read timeout 500 ms), `…000b` (empty response), `…0007` (500),
  `…0008` (`not json`) **When** loaded **Then** 503 `HEARING_UNAVAILABLE` in under 3 s, 503
  `HEARING_UNAVAILABLE`, 502 `DEPENDENCY_FAILED`, 502 `DEPENDENCY_FAILED`; exactly 1 hearing request
  each.
- Test: `GetSubmissionIT.getSubmission_hearingUnavailableOrFailed_should_answerItsCodeAfterOneCall` (parameterised)
- To be proven by: status, code, elapsed time for the timeout row, `verify(exactly(1), …)`. The
  production 5 s value is proven by TS-708; together they stand for AC-034's "about 6 s".

**TS-411 — Crown hearing, nothing saved: `NOT_STARTED`, cannot edit**
- Refs: ADR-002, ADR-007 · Tier: IT
- **Given** `…0002` **When** loading 2026-12-01 **Then** 200 `NOT_STARTED`, `rules.canEdit` false
  (`daySits && magistrates`), others false.
- Test: `GetSubmissionIT.getSubmission_crownHearingNotStarted_should_answerCanEditFalse`
- To be proven by: rules assertions.

**TS-412 — The state and rules table of design §10**
- Refs: AC-008, AC-001, AC-003, AC-004 · FR-006, FR-008 · ADR-002 · Tier: unit (+ one IT row)
- **Given** each row: `NOT_STARTED` sits + Magistrates' → `{T,F,F}`; not sitting → `{F,F,F}`; Crown →
  `{F,F,F}`; `DRAFT` sits + non-empty → `{T,F,T}`; `DRAFT` not sitting → `{F,F,F}`; `DRAFT` sits +
  empty tree → `{T,F,F}`; `DRAFT` updating (`basedOnVersion` 2) sits → `{T,F,T}`; `DRAFT` with latest
  version `SENDING` → `canSubmit` false; `SUBMITTED` sits → `{F,T,F}`; `SUBMITTED` not sitting →
  `{F,F,F}`. `hasUnsubmittedChanges` true only for `DRAFT`. **And** (IT) `…000c` on 2026-07-01 →
  `canEdit` true (BST sitting), on 2026-06-30 → false.
- Test: `SubmissionStateAssemblerTest.assemble_eachStateAndCondition_should_computeRules` (parameterised);
  `GetSubmissionIT.getSubmission_bstSittingDay_should_matchLondonDate`
- To be proven by: one parameterised row per line; the IT asserts `rules` for both dates.

**TS-413 — `latestVersion` fields (dormant)**
- Refs: AC-005, AC-006 · FR-005 · Tier: unit
- **Given** no `SUBMITTED` row → absent; version 2 with email `SENT` → `sentAt` only; `FAILED_TO_SEND`
  → `failedAt` only; `PENDING`/`SENDING` → neither; fields `version`, `submittedBy`, `submittedAt`,
  `reasonForUse`, `reasonForUseText`, `priority`, `notificationStatus` from the row.
- Test: `SubmissionStateAssemblerTest.assemble_latestVersion_should_carryEmailOutcome` (parameterised);
  `VersionSummaryMapperTest.map_eachEmailStatus_should_setOnlyItsTimestamp`
- To be proven by: field and null assertions; serialised JSON has no `null` values.

**TS-414 — Only submitted versions: `SUBMITTED` state (dormant)**
- Refs: AC-004, AC-008 · FR-004, FR-005 · Tier: IT
- **Given** seeded `SUBMITTED` version 1 (`row_version` 3) and version 2 (`row_version` 6) for (H1,
  2026-12-01), no DRAFT **When** loaded **Then** `SUBMITTED`, `draftVersion` 6, `basedOnVersion` 2,
  `hasUnsubmittedChanges` false, `ETag: "6"`, `rules` `{false, true, false}`, `latestVersion.version` 2,
  tree from version 2 filtered.
- Test: `SaveDraftDormantIT.getSubmission_onlySubmittedVersions_should_answerSubmittedFromLatest`
- To be proven by: field assertions. Seeding satisfies `chk_sub_status_version` (version set,
  `submitted_at`/`submitted_by` set for `SUBMITTED`).

**TS-415 — Draft based on a version whose email failed (dormant)**
- Refs: AC-005 · FR-003, FR-005 · Tier: IT
- **Given** seeded version 2 `SUBMITTED`, a `submission_email` row for version 2 `FAILED_TO_SEND` at F,
  and a DRAFT with `based_on_id` = version 2's `id` **When** loaded **Then** `DRAFT`, `basedOnVersion` 2,
  `latestVersion` `{version 2, notificationStatus FAILED_TO_SEND, failedAt F}` and no `sentAt` key.
- Test: `SaveDraftDormantIT.getSubmission_draftBasedOnFailedVersion_should_showFailedLatestVersion`
- To be proven by: field and key-absence assertions.

**TS-416 — Malformed path on load is 400 before any call**
- Refs: AC-035 · FR-028 · Tier: IT
- **Given** `hearingId` `not-a-uuid`, and `hearingDay` `2026-13-01` **When** loaded **Then** 400
  `INVALID_REQUEST`; 0 hearing requests.
- Test: `GetSubmissionIT.getSubmission_malformedPath_should_answer400BeforeAnyCall` (parameterised)
- To be proven by: status, code, WireMock verify 0. Note: an unknown path is refused 403 by the
  filter before binding; these paths match the `get-submission` route and reach binding (assert
  400, not 403; if the route pattern does not match a non-UUID segment, record the 403 as the
  actual behaviour and raise it).

**TS-417 — `DraftMapper` builds the contract tree with names from the snapshot**
- Refs: FR-025, FR-026 · ADR-006 · Tier: unit
- **Given** stored content and the H1 snapshot **Then** each `ResultCase` has `caseUrn`, each
  `ResultDefendant` `name`; unselected defendants have `offences: []`; offence `number`/`title`/
  `wording` and application `title` as stored; `announcedTime` raw.
- Test: `DraftMapperTest.toResultTree_storedContent_should_fillUrnsAndNamesFromSnapshot`
- To be proven by: field assertions.

**TS-418 — Controller sets the ETag from `draftVersion`**
- Refs: FR-001, FR-010 · Tier: unit
- **Given** a mocked `SubmissionService` returning a state with `draftVersion` 3 **When** MockMvc GETs
  **Then** header `ETag: "3"`; `discardDraftChanges` still answers 501.
- Test: `SubmissionControllerTest.getSubmission_state_should_setStrongEtagFromDraftVersion`;
  `SubmissionControllerTest.discardDraftChanges_notOverridden_should_answer501`
- To be proven by: MockMvc header and status assertions (standalone setup, no Spring Boot context).

**TS-419 — `StubControllersIT` moves `getSubmission` from 501 to 200**
- Refs: FR-001 · CLAUDE.md checklist 2 · Tier: IT
- **Given** the changed `StubControllersIT` (now registers `cqrs.client.base-url`) **When** the CPR and
  System users GET `/hearings/H1/2026-12-01/submission` **Then** 200; the other user 403.
- Test: `StubControllersIT.getSubmission_by_each_user_should_answer_200_when_admitted_and_403_otherwise`
- To be proven by: status assertions; the GET row is removed from the 501 `@CsvSource`.

### Story 6 — Reason for use
**Jira: [CRA-500](https://hmcts.atlassian.net/browse/CRA-500) (Story 6)**

Default context = switch **off** (ADR-003 as updated). TS-601 and TS-607 run in the default
context (`SaveDraftIT`); TS-602 to TS-605, TS-609, TS-611 and TS-612 run in `SaveDraftReasonsIT`
(switch **on**).

**TS-601 — Reason required: absent, empty or whitespace**
- Refs: AC-038 · FR-031 · ADR-003 · Tier: unit + IT
- **Given** B-MIN without `reasonForUse`, with `""`, with `"   "` **When** saved on a new day **Then**
  422 `RULES_FAILED` with `{code REASON_REQUIRED, field reasonForUse}`; 0 reference data requests;
  no row. Holds with the switch off (default) **and** on.
- Test: `ReasonForUseServiceTest.check_blankCode_should_failRequiredWithoutCall` (parameterised over
  the switch too); `SaveDraftIT.saveDraft_reasonMissingOrBlank_should_answer422ReasonRequired`
  (parameterised, default context); `SaveDraftReasonsIT.saveDraft_reasonMissingOrBlank_should_answer422ReasonRequired`
- To be proven by: error list assertions; `verifyNoInteractions(referenceDataClient)`; WireMock verify 0.

**TS-602 — A valid reason: one call for London today, wording stored**
- Refs: FR-032 · ADR-003 · Tier: IT (switch on)
- **Given** the switch on and B-MIN with `VALID_CODE` **When** saved on a new day **Then** 200; exactly 1 reference data
  request with `CJSCPPUID: 2222…`, `Accept: application/vnd.referencedata.query.unstructured-draft-reasons+json`
  and `date` = today in Europe/London; the row's `reason_for_use` `VALID_CODE` and
  `reason_for_use_text` = that entry's `reasonText`.
- Test: `SaveDraftReasonsIT.saveDraft_validReason_should_storeCodeAndWording`
- To be proven by: WireMock request assertions (date compared with `LocalDate.now(ZoneId.of("Europe/London"))`
  read in the test, or a fixed `Clock`); `JdbcTemplate` column reads.

**TS-603 — An unknown reason is `REASON_INVALID`; the call is made as the system user**
- Refs: AC-039 · FR-032 · NFR-004 · ADR-003 · Tier: IT (switch on)
- **Given** the switch on and B-MIN with `NOT_A_REASON`, caller `1111…` **When** saved **Then** 422 with `{REASON_INVALID,
  reasonForUse}`; the one reference data request carried `CJSCPPUID: 2222…` (had it carried
  `1111…`, the priority-5 stub would answer 403 and the save would be 502).
- Test: `SaveDraftReasonsIT.saveDraft_unknownReason_should_answer422ReasonInvalidCalledAsSystemUser`
- To be proven by: status and error assertions; `verify(exactly(1), getRequestedFor(…).withHeader("CJSCPPUID", equalTo("2222…")))`.

**TS-604 — A retired code already saved on the draft is accepted without a call**
- Refs: AC-040 · FR-032 · NFR-002 · ADR-003 · Tier: unit + IT (switch on)
- **Given** the switch on, a DRAFT saved (through the API) with `VOLUME_IN_COURTROOM` (wording W stored), then the reference data
  variant without `VOLUME_IN_COURTROOM` **When** saved again with `VOLUME_IN_COURTROOM` and `If-Match: "1"` **Then** 200
  `ETag: "2"`; 0 reference data requests for the second save; `reason_for_use_text` still W.
- Test: `ReasonForUseServiceTest.check_codeEqualsSavedCode_should_acceptWithStoredWordingWithoutCall`;
  `SaveDraftReasonsIT.saveDraft_retiredCodeAlreadySaved_should_saveWithoutReferenceDataCall`
- To be proven by: WireMock request count across the two saves (1 then 0); column read.

**TS-605 — A different retired code is refused**
- Refs: AC-041 · FR-032 · ADR-003 · Tier: IT (switch on)
- **Given** TS-604's draft **When** saved with `OLD_REASON` **Then** 422 `REASON_INVALID`; row unchanged.
- Test: `SaveDraftReasonsIT.saveDraft_otherRetiredCode_should_answer422ReasonInvalid`
- To be proven by: error assertions; row snapshot equality.

**TS-606 — No exemption on a first save**
- Refs: FR-032 · ADR-003 · Tier: unit
- **Given** a `NOT_STARTED` day and the list without `VOLUME_IN_COURTROOM` **When** `VOLUME_IN_COURTROOM` is checked with no
  exemption **Then** `REASON_INVALID` after one call.
- Test: `ReasonForUseServiceTest.check_retiredCodeOnFirstSave_should_failInvalid`
- To be proven by: result assertion; `verify(referenceDataClient, times(1))`.

**TS-607 — Default (switch off): `REASON_REQUIRED` kept, `REASON_INVALID` skipped, no call, wording `NULL`**
- Refs: FR-031, FR-032, NFR-007 · ADR-003 (updated: default `false`) · Tier: IT (default context) + unit
- **Given** the default context (no `CP_UD_REASONS_VALIDATION_ENABLED` set, so `false`) **When** B-MIN is
  saved with `NOT_A_REASON` **Then** 200 `ETag: "1"`, 0 reference data requests, `reason_for_use`
  `NOT_A_REASON`, `reason_for_use_text` `NULL`; **when** saved with `VALID_CODE` **then** also 0
  requests and wording `NULL`; **when** saved with a blank reason **then** 422 `REASON_REQUIRED`;
  **and** start-up logged exactly one line saying reason validation is off.
- Test: `SaveDraftIT.saveDraft_defaultSwitchOffUnknownCode_should_saveWithoutCall`;
  `SaveDraftIT.saveDraft_defaultSwitchOffValidCode_should_storeNullWording`;
  `ReasonForUseServiceTest.check_switchOff_should_acceptAnyNonBlankCodeWithoutCall`;
  `ClientsConfigTest.startup_switchOff_should_logValidationOffOnce`;
  `ClientsConfigTest.startup_switchOn_should_notLogValidationOff`
- To be proven by: status, WireMock verify 0, column reads. The start-up line is asserted with
  `ApplicationContextRunner` and a Logback `ListAppender` (a cached IT context cannot capture its own
  start-up output reliably): once with the property absent (one line), once with it `true` (none).

**TS-608 — "Today" is the Europe/London calendar date**
- Refs: FR-032 · ADR-003 · Tier: unit
- **Given** a `Clock` fixed at `2026-06-30T23:30:00Z` **Then** the client is asked for 2026-07-01;
  at `2026-12-31T23:30:00Z` **then** 2026-12-31.
- Test: `ReasonForUseServiceTest.check_clockNearMidnight_should_askForLondonToday` (parameterised)
- To be proven by: `verify(referenceDataClient).getReasonsForUse(expectedDate)`.

**TS-609 — Reference data timeout is 503, error is 502; nothing written**
- Refs: AC-042 · FR-033 · ADR-003 · Tier: IT (switch on)
- **Given** the switch on, the 2 s delay variant (IT read timeout 300 ms), and the 500 variant **When** B-MIN with
  `VALID_CODE` is saved on a new day **Then** 503 `DEPENDENCY_UNAVAILABLE`, and 502
  `DEPENDENCY_FAILED`; 0 rows; exactly 1 reference data request each.
- Test: `SaveDraftReasonsIT.saveDraft_referenceDataUnavailableOrFailed_should_answerItsCodeAndWriteNothing` (parameterised)
- To be proven by: status, code, row count, WireMock verify.

**TS-610 — Reference data client: request, failures, no retry**
- Refs: AC-039, AC-042 · FR-032, FR-033 · ADR-003, ADR-011, ADR-012 · Tier: client
- **Given** WireMock **When** `getReasonsForUse(2026-12-01)` **Then** one GET with `date=2026-12-01`,
  the vendor `Accept`, `CJSCPPUID` = the configured system user; 200 with unmapped fields → parsed;
  403, 404, 500, `not json`, an entry without `reasonCode` → `DependencyFailedException(REFERENCE_DATA)`;
  delay over the read timeout and `EMPTY_RESPONSE` → `DependencyUnavailableException(REFERENCE_DATA)`;
  exactly 1 request in every case.
- Test: `ReferenceDataClientImplTest.getReasonsForUse_ok_should_sendOneRequestAsSystemUser`;
  `ReferenceDataClientImplTest.getReasonsForUse_failure_should_mapAndNotRetry` (parameterised)
- To be proven by: WireMock verify with headers and query; exception types.

**TS-611 — Reasons are not cached**
- Refs: NFR-002 · ADR-003 · Tier: IT (switch on)
- **Given** the switch on and a new day **When** B-MIN with `VALID_CODE` is saved, then saved again with another valid
  code (not exempt) **Then** 2 reference data requests in total.
- Test: `SaveDraftReasonsIT.saveDraft_twiceWithChangedReason_should_callReferenceDataEachTime`
- To be proven by: WireMock request count.

**TS-612 — Changing a saved reason to another valid one updates the wording**
- Refs: FR-032 · ADR-003 · Tier: IT (switch on)
- **Given** the switch on and a draft with `VOLUME_IN_COURTROOM` (list still has it) **When** saved with `VALID_CODE` **Then** 200, the
  row has `VALID_CODE` and its `reasonText`.
- Test: `SaveDraftReasonsIT.saveDraft_changedValidReason_should_replaceCodeAndWording`
- To be proven by: column reads (can share TS-611's flow).

### Story 5 — Save (`saveDraft`)
**Jira: [CRA-501](https://hmcts.atlassian.net/browse/CRA-501) (Story 5A), [CRA-502](https://hmcts.atlassian.net/browse/CRA-502) (Story 5B)**

#### First save, court centre and room, Magistrates', day sitting

**TS-501 — First save creates the draft**
- Refs: AC-010, AC-046 · FR-010, FR-013, FR-037 · ADR-005, ADR-010 · Tier: IT
- **Given** H1 on 2026-12-01 `NOT_STARTED` **When** the CPR user PUTs B-FULL with `If-Match: "0"`
  **Then** 200, `ETag: "1"`, `DRAFT`, `draftVersion` 1, `hasUnsubmittedChanges` true, a new
  `submissionId` (UUID), `updatedBy` `1111…`, `updatedAt` present, `rules` `{true, false, true}`;
  exactly one row for (H1, 2026-12-01): `status` `DRAFT`, `row_version` 1, `submission_version` and
  `based_on_id` `NULL`, `court_centre_id` CC1, `court_room_id` CR1, `updated_by` `1111…`,
  `reason_for_use` `VALID_CODE` and `reason_for_use_text` `NULL` (default context, switch off;
  the wording is proven with the switch on in TS-602); no column or `content` key holds a name, URN
  or email address.
- Test: `SaveDraftIT.saveDraft_firstSaveOfDay_should_createDraftRowVersionOne`
- To be proven by: response and column assertions; a scan of `content::text` and every text column
  for `Alexa`, `SYNTHETICA`, `Synthetic Widgets`, `TESTURN0001`, `TESTPAR0002`, `@`.

**TS-502 — Court centre and room fall back to the hearing's**
- Refs: AC-010 · FR-013 · ADR-005 · Tier: IT
- **Given** H1 on 2026-12-02 (the day entry has no IDs) **When** B-MIN is saved with `"0"` **Then** the
  row has CCH and CRH.
- Test: `SaveDraftIT.saveDraft_dayEntryWithoutLocation_should_useHearingCourtCentre`
- To be proven by: column reads.

**TS-503 — Court centre and room are refreshed on every save**
- Refs: FR-015 · ADR-005 · Tier: IT
- **Given** a draft saved with CR1 **When** the hearing variant moves 2026-12-01 to CR2 and the draft is
  saved again with `"1"` **Then** the row has CR2.
- Test: `SaveDraftIT.saveDraft_hearingMovedRoom_should_refreshCourtRoom`
- To be proven by: column read after each save.

**TS-504 — No room anywhere: 502, nothing written, metric counted**
- Refs: FR-013 · ADR-005 · Tier: IT
- **Given** `…000a` on 2026-12-01 **When** B-MIN with `VALID_CODE` is saved with `"0"` **Then** 502
  `DEPENDENCY_FAILED`; 0 rows; `unstructured_drafts.court_room.missing` +1; one WARN line with the
  hearing ID and day only.
- Test: `SaveDraftIT.saveDraft_hearingWithoutRoom_should_answer502AndCountIt`
- To be proven by: status, row count, `MeterRegistry` counter before/after, `OutputCaptureExtension`.

**TS-505 — Not a Magistrates' hearing on the first save: 422**
- Refs: AC-015 · FR-013 · ADR-007 · Tier: IT
- **Given** `…0002` (Crown), and H1's variant without `jurisdictionType`, both `NOT_STARTED` **When**
  B-MIN is saved with `"0"` **Then** 422 `RULES_FAILED` with an error `NOT_MAGISTRATES_HEARING` (no
  `field`); 0 rows.
- Test: `SaveDraftIT.saveDraft_notMagistratesFirstSave_should_answer422` (parameterised)
- To be proven by: error list, row count.

**TS-506 — The Magistrates' check is made on the first save only**
- Refs: FR-013 · ADR-007 · Tier: IT
- **Given** a seeded DRAFT (`row_version` 1) for (`…0002`, 2026-12-01) **When** saved with `"1"` **Then**
  200 `ETag: "2"` (no `NOT_MAGISTRATES_HEARING`).
- Test: `SaveDraftIT.saveDraft_laterSaveOnCrownHearing_should_notRecheckJurisdiction`
- To be proven by: status. A Crown draft can only exist by seeding; the test pins FR-013's "first
  save only".

**TS-507 — Day not sitting: 422 `HEARING_DAY_NOT_FOUND` on every save**
- Refs: AC-016 · FR-013 · ADR-004 (i) · Tier: IT
- **Given** `…0003` on 2026-12-01 (cancelled), `NOT_STARTED`; and a seeded DRAFT on the same day **When**
  saved with `"0"` and, for the draft, with its version **Then** 422 with `HEARING_DAY_NOT_FOUND` both
  times; nothing inserted or changed.
- Test: `SaveDraftIT.saveDraft_dayNotSitting_should_answer422EveryTime` (parameterised)
- To be proven by: error list; row count and snapshot.

**TS-508 — Hearing not found on save: 422 `HEARING_DAY_NOT_FOUND` only**
- Refs: AC-016 · FR-027 · ADR-004 (ii) · Tier: IT
- **Given** `…0004` (`{}`) and `…0009` (404), `NOT_STARTED` **When** B-MIN is saved with `"0"` **Then** 422
  whose errors are exactly `[HEARING_DAY_NOT_FOUND]` (no `NOT_MAGISTRATES_HEARING`: there is no
  snapshot to judge); 0 rows; 0 reference data requests in the default context. With the switch on
  (`SaveDraftReasonsIT`) the same request still makes exactly 1 reference data call: all rules are
  evaluated (ADR-008).
- Test: `SaveDraftIT.saveDraft_hearingNotFound_should_answer422HearingDayNotFound` (parameterised);
  `SaveDraftReasonsIT.saveDraft_hearingNotFound_should_stillCheckReason`
- To be proven by: error list equality; row count; reference data request count 0 (default) and 1
  (switch on).

**TS-509 — Hearing failures on save: 403 / 503 / 502, nothing else happens**
- Refs: AC-033, AC-034, AC-024 · FR-020, FR-027 · ADR-004, ADR-008, ADR-011 · Tier: IT
- **Given** `…0005`, `…0006`, `…000b`, `…0007`, `…0008` **When** B-MIN is saved with `"0"` **Then** 403
  `DEPENDENCY_ACCESS_DENIED`, 503 `HEARING_UNAVAILABLE`, 503 `HEARING_UNAVAILABLE`, 502, 502; exactly
  1 hearing request; 0 reference data requests; 0 rows.
- Test: `SaveDraftIT.saveDraft_hearingFailure_should_answerItsCodeAndDoNothingElse` (parameterised)
- To be proven by: status, code, WireMock counts, row count.

#### Later saves, If-Match and the order of checks

**TS-510 — A later save replaces the draft and bumps the version**
- Refs: AC-018 · FR-015 · ADR-010; design risk 5 · Tier: IT
- **Given** a draft saved by `1111…` with B-FULL (`ETag: "1"`) **When** the System user saves B-MIN
  with `If-Match: "1"` **Then** 200 (not 412) with `ETag: "2"`; stored `content` equals B-MIN's tree
  (after filtering); `priority` and `announced_time` `NULL` (absent in B-MIN, replaced whole);
  `updated_by` `2222…`; `id` and `submission_id` unchanged.
- Test: `SaveDraftIT.saveDraft_laterSaveMatchingVersion_should_replaceWholeDraft`
- To be proven by: response, column and snapshot comparisons.

**TS-511 — Stale `If-Match` is 409 with the current saver; nothing else happens**
- Refs: AC-012 · FR-012 · ADR-008 · Tier: IT
- **Given** a seeded DRAFT `row_version` 4, `updated_by` U2, `updated_at` T2 **When** saved with `"3"`
  **Then** 409 `DRAFT_CHANGED` (`ConflictProblem`) with `updatedBy` U2 and `updatedAt` T2; row unchanged;
  exactly 1 hearing request; 0 reference data requests.
- Test: `SaveDraftIT.saveDraft_staleIfMatch_should_answer409WithCurrentSaver`
- To be proven by: body, row snapshot, WireMock counts.

**TS-512 — `If-Match: "0"` when a draft exists is 409**
- Refs: AC-013 · FR-012 · Tier: IT
- **Given** a DRAFT at `row_version` 1 **When** saved with `"0"` **Then** 409 `DRAFT_CHANGED` with the
  saver's details; still one DRAFT row.
- Test: `SaveDraftIT.saveDraft_ifMatchZeroWhenDraftExists_should_answer409`
- To be proven by: status, row count.

**TS-513 — A non-zero `If-Match` on a new day is 409 without saver details**
- Refs: FR-012 · ADR-008 · Tier: IT
- **Given** `NOT_STARTED` **When** saved with `"3"` **Then** 409 with no `updatedBy`/`updatedAt` keys; 0 rows.
- Test: `SaveDraftIT.saveDraft_nonZeroIfMatchOnNewDay_should_answer409WithoutSaver`
- To be proven by: key-absence assertions.

**TS-514 — A stale save by a user hearing refuses gets 403, not 409**
- Refs: AC-033 · NFR-004 · ADR-008 · Tier: IT
- **Given** a seeded DRAFT (`row_version` 4, U2) for (`…0005`, 2026-12-01) **When** the CPR user saves
  with `"3"` **Then** 403 `DEPENDENCY_ACCESS_DENIED`; the body contains neither U2 nor any time.
- Test: `SaveDraftIT.saveDraft_staleIfMatchHearingRefusesUser_should_answer403Not409`
- To be proven by: status and body assertions.

**TS-515 — Structure rules are checked before the hearing call**
- Refs: AC-036 · ADR-008 · Tier: IT
- **Given** `…0005` (forbidden) **When** saved with `{"cases":[],"applications":[]}` and `"0"` **Then**
  400 `INVALID_REQUEST`; 0 hearing requests.
- Test: `SaveDraftIT.saveDraft_brokenStructure_should_answer400BeforeHearingCall`
- To be proven by: status; WireMock verify 0.

**TS-516 — 409 comes before any 422**
- Refs: AC-012, AC-043 · ADR-008 · Tier: IT
- **Given** a seeded DRAFT `row_version` 4 **When** saved with `"3"`, no reason and a 10,001-character
  text **Then** 409 (not 422); 0 reference data requests.
- Test: `SaveDraftIT.saveDraft_staleWithRuleErrors_should_answer409First`
- To be proven by: status; WireMock verify 0.

**TS-517 — All 422 errors in one response**
- Refs: AC-043, AC-037 · FR-034 · ADR-008 · Tier: IT
- **Given** `…0003` on 2026-12-01 (cancelled), `NOT_STARTED` **When** saved with `"0"`, no reason and two
  10,001-character offence texts **Then** one 422 whose `errors` are `HEARING_DAY_NOT_FOUND`,
  `REASON_REQUIRED` (`reasonForUse`) and two `TEXT_TOO_LONG` with their paths; `detail` is the fixed
  sentence and contains no request value; 0 rows.
- Test: `SaveDraftIT.saveDraft_severalRulesFail_should_listAllIn422`
- To be proven by: error list (order as design §8.2 S7); `detail` equality.

**TS-518 — The reason is checked even when a hearing rule failed**
- Refs: FR-034 · ADR-008 · Tier: IT (switch on)
- **Given** the switch on, `…0002` (Crown), `NOT_STARTED` **When** saved with `NOT_A_REASON` **Then** 422 listing
  `NOT_MAGISTRATES_HEARING` and `REASON_INVALID`; exactly 1 reference data request.
- Test: `SaveDraftReasonsIT.saveDraft_crownWithInvalidReason_should_listBothErrors`; and in the
  default context `SaveDraftIT.saveDraft_crownWithUnknownReasonSwitchOff_should_listOnlyNotMagistrates`
  (422 with `NOT_MAGISTRATES_HEARING` only, 0 reference data requests)
- To be proven by: error list; WireMock count.

**TS-519 — Reference data fails while another rule failed (open point OP-1)**
- Refs: FR-033, FR-034 · ADR-008 · Tier: IT (switch on)
- **Given** the switch on, `…0002` (Crown) and the reference data 500 variant **When** saved with `VALID_CODE` **Then**
  502 `DEPENDENCY_FAILED` (the dependency failure is thrown; the collected 422 is not returned).
- Test: `SaveDraftReasonsIT.saveDraft_ruleFailedAndReferenceDataFails_should_answer502`
- To be proven by: status. The ADRs do not say which wins; this pins what design §8.2 implies. See
  §6 OP-1.

**TS-520 — Order of checks, with mocks**
- Refs: FR-011, FR-012, FR-029, FR-034 · ADR-008, ADR-010 · Tier: unit
- **Given** mocks of every collaborator **When** `SubmissionService.save` runs **Then** `InOrder`:
  structure validator → hearing client → query service → (If-Match compare) → rules validator →
  reason service → hearing check → writer → assembler. On 400 the hearing client is never called;
  on a hearing failure the query service is never called; on 409 the rules validator, reason service
  and writer are never called; on 422 the hearing check and writer are never called; on a writer
  `DraftChangedException` from the unique index, the query service is called a second time for the
  winner. No reference data call on load.
- Test: `SubmissionServiceTest.save_eachOutcome_should_callCollaboratorsInOrder` (parameterised over
  outcomes); `SubmissionServiceTest.load_should_neverCallReferenceData`
- To be proven by: Mockito `InOrder`, `verifyNoInteractions`, `verify(…, times(2))`.

#### Validation (400 and 422)

**TS-521 — Text length: 10,000 saves, 10,001 fails with its path**
- Refs: AC-037 · FR-030 · ADR-009 · Tier: unit + IT
- **Given** D1's offences [O11 10,001 chars, O12 10,000, O13 10,001] **When** saved **Then** 422 with two
  `TEXT_TOO_LONG` errors, fields `cases[0].defendants[0].offences[0].text` and
  `cases[0].defendants[0].offences[2].text`; 0 rows. **Given** O11 of exactly 10,000 alone **then** 200.
- Test: `SaveDraftIT.saveDraft_textsOverLimit_should_answer422WithFieldPaths`;
  `SaveDraftIT.saveDraft_textAtLimit_should_save`;
  `DraftRulesValidatorTest.validate_textLengths_should_flagOnlyOverLimit`
- To be proven by: error list equality; row counts.

**TS-522 — Paths for application and cloned offence texts**
- Refs: FR-030 · ADR-009 · Tier: unit
- **Given** A1 text 10,001 and A1's O21 text 10,001 at `applications[0]` **Then** fields
  `applications[0].text` and `applications[0].offences[0].text`.
- Test: `DraftRulesValidatorTest.validate_applicationTexts_should_nameApplicationPaths`
- To be proven by: error list.

**TS-523 — Counting is `String.length()` (UTF-16 code units)**
- Refs: FR-030 · ADR-009 · Tier: unit + IT
- **Given** 5,000 × U+1F600 (length 10,000) **Then** valid; plus one `a` (length 10,001) **then**
  `TEXT_TOO_LONG`; a text with `\n` line endings counted as sent (no normalisation).
- Test: `DraftRulesValidatorTest.validate_surrogatePairs_should_countUtf16Units`;
  `SaveDraftIT.saveDraft_emojiTextAtLimit_should_save`
- To be proven by: validator result; IT status 200 and stored text equal to the one sent.

**TS-524 — Over the schema bound is 400, not 422**
- Refs: FR-028, FR-030 · ADR-012 · Tier: IT
- **Given** an offence text of 100,001 characters **Then** 400 `INVALID_REQUEST`, 0 hearing requests;
  **given** 100,000 **then** 422 `TEXT_TOO_LONG`.
- Test: `SaveDraftIT.saveDraft_textOverSchemaBound_should_answer400`
- To be proven by: status; WireMock count.

**TS-525 — Text length is judged on the tree as sent**
- Refs: FR-030 · design §8.2 S7 · Tier: IT
- **Given** cases [C9 (not in the hearing) with an offence text of 10,001, C1 valid] **Then** 422
  `TEXT_TOO_LONG` at `cases[0].defendants[0].offences[0].text` (the item would have been removed by
  the check, but the rule runs first, on the request's indices).
- Test: `SaveDraftIT.saveDraft_overLimitTextOnItemNotInHearing_should_stillAnswer422`
- To be proven by: error field equality.

**TS-526 — Malformed requests are 400 `INVALID_REQUEST` before any call**
- Refs: AC-035, AC-047 · FR-028 · ADR-012 · Tier: IT
- **Given** each: body `{not json`; `priority` `"LOW"`; an offence without `number`; an offence without
  `title`; an application without `subjectDefendantId`; `selected` `"yes"`; a defendant without
  `defendantId`; `reasonForUse` of 51 characters; `announcedTime` `"10:45:"` (6 characters); body
  with `SYNTH-TEXT-MARKER` in a wrongly typed field **When** saved with `"0"` **Then** 400
  `INVALID_REQUEST` (`CodedProblem`); 0 hearing requests; the body never contains the marker.
- Test: `SaveDraftIT.saveDraft_malformedBody_should_answer400BeforeAnyCall` (parameterised);
  `SaveDraftIT.saveDraft_malformedPath_should_answer400BeforeAnyCall` (non-UUID `hearingId`,
  `hearingDay` `2026-13-01`)
- To be proven by: status, code, WireMock verify 0, body does not contain the marker.

**TS-527 — Unknown properties are ignored and not stored**
- Refs: AC-035 · FR-028 · ADR-012 · Tier: IT + unit
- **Given** B-MIN with `"extra": true` at the top level and `"note": "x"` inside a case, a defendant,
  an offence and an application **When** saved **Then** 200 `ETag: "1"`; `content::text` has no
  `extra` or `note` key.
- Test: `SaveDraftIT.saveDraft_unknownProperties_should_ignoreThemAndSave`;
  `DraftContentMapperTest.toContent_requestWithReadOnlyFields_should_dropThem`
- To be proven by: status; JSON-path absence on the stored content.

**TS-528 — Missing `applications` (or `cases`) is treated as empty; both missing is 400**
- Refs: FR-028, FR-029 · ADR-012, OQ-026 · Tier: IT
- **Given** B-MIN without `applications` **Then** 200; **given** a body with only `reasonForUse` **then**
  400 (structure: no case or application).
- Test: `SaveDraftIT.saveDraft_missingArray_should_treatAsEmpty`;
  `SaveDraftIT.saveDraft_bothArraysMissing_should_answer400`
- To be proven by: status. Revisit if contract 0.0.4 fixes OQ-026 (missing would become 400).

**TS-529 — Tree structure rules (as sent)**
- Refs: AC-036 · FR-029 · Tier: unit + IT
- **Given** each: `cases: []` + `applications: []`; a case with only unselected defendants; a selected
  defendant with `offences: []`; an unselected defendant with one offence **Then** 400
  `INVALID_REQUEST`; **given** `cases: []` with one valid application **then** structure passes.
- Test: `DraftStructureValidatorTest.validate_eachBrokenRule_should_refuse` (parameterised);
  `DraftStructureValidatorTest.validate_applicationsOnly_should_pass`;
  `SaveDraftIT.saveDraft_brokenTreeStructure_should_answer400` (parameterised)
- To be proven by: exception type; IT status and WireMock verify 0.

**TS-530 — A tree valid as sent but emptied by the check is stored**
- Refs: FR-022 · ADR-006 (decision 6), ADR-002 · Tier: IT
- **Given** a body with only C9 (D9 selected, O99) **When** saved with `"0"` **Then** 200, `ETag: "1"`,
  stored `cases: []`, `applications: []`, `rules.canSubmit` false, `canEdit` true.
- Test: `SaveDraftIT.saveDraft_everythingFilteredOut_should_storeEmptyTree`
- To be proven by: response rules; stored content.

#### The hearing check through the API

**TS-531 — Items not in the hearing are removed and the save succeeds**
- Refs: AC-025, AC-026, AC-027, AC-028, AC-029 · FR-021 to FR-023 · ADR-006 · Tier: IT
- **Given** B-FULL changed in one way per row: (a) D3 placed under C1; (b) O99 added to D1; (c) C9 added
  with A2 relinked to [C9]; (d) D2 `selected: false` with `offences: []` (A1's subject M2 no longer
  selected); (e) A1 `linkedCaseIds` [C1, C2] with C2 removed from the request **When** saved with `"0"`
  **Then** 200 and the stored and returned tree lack (a) D3 under C1, (b) O99, (c) C9 and A2 with O91,
  (d) A1 with its O21 clone (D2's case-side state as sent), (e) A1.
- Test: `SaveDraftIT.saveDraft_itemNotInHearing_should_removeItAndSave` (parameterised)
- To be proven by: JSON-path assertions on the response and on `content::text`.

**TS-532 — Removals are logged by ID only**
- Refs: AC-030 · FR-024 · NFR-001 · Tier: IT
- **Given** row (b) of TS-531 **Then** the captured output has `hearing check removed kind=OFFENCE
  itemId=0ff00000-0000-4000-8000-000000000099` with `hearingId`, `hearingDay`, `submissionId` and
  `operation=SAVE`, and none of the `SYNTH-` markers, names or URNs.
- Test: `SaveDraftIT.saveDraft_removal_should_logKindAndIdOnly`
- To be proven by: `@ExtendWith(OutputCaptureExtension.class)` and `CapturedOutput` assertions.

**TS-533 — Forged URN and name are ignored; hearing values are returned**
- Refs: AC-031 · FR-025 · ADR-006 (decision 8), ADR-012 · Tier: IT
- **Given** B-FULL with C1 `caseUrn` `"XX"` and D1 `name` `"Forged NAME"` **When** saved and then loaded
  **Then** both responses show `TESTURN0001` and `Alexa SYNTHETICA`; `content::text` contains neither
  `XX`-valued `caseUrn` nor `Forged` (no `caseUrn` or `name` key at all).
- Test: `SaveDraftIT.saveDraft_forgedUrnAndName_should_returnHearingValues`
- To be proven by: JSON-path on both responses; stored-content key absence.

**TS-534 — Offence number and title are kept as sent; change labels are dropped**
- Refs: AC-032 · FR-026 · Tier: IT
- **Given** O11 `number` `"1A"` and `title` `SYNTH-TITLE-DIFFERENT`, and `changeType`/`previousText` on O11
  **When** saved **Then** response and stored content have `"1A"` and the sent title; neither
  `changeType` nor `previousText` is returned or stored.
- Test: `SaveDraftIT.saveDraft_offenceTextFieldsAndChangeLabels_should_keepTextDropLabels`
- To be proven by: JSON-path assertions.

**TS-535 — The same offence ID under a defendant and as a cloned offence keeps two texts**
- Refs: story AC3, AC7 · FR-021 · ADR-006 · Tier: IT
- **Given** B-FULL **When** saved and loaded **Then** D2's O21 has `SYNTH-TEXT-O21-CASE` and A1's O21 has
  `SYNTH-TEXT-O21-CLONED`, in both the response and the stored content.
- Test: `SaveDraftIT.saveDraft_sameOffenceIdInCaseAndApplication_should_keepBothTexts`
- To be proven by: JSON-path on both locations.

**TS-536 — A subset is saved as sent; nothing is added**
- Refs: FR-022 · ADR-012, ADR-006 (decision 7) · Tier: IT
- **Given** B-MIN **When** saved **Then** the stored and returned tree is exactly B-MIN's (no D2, O12, C2,
  A1 or A2).
- Test: `SaveDraftIT.saveDraft_subsetOfHearing_should_storeExactlyTheSubset`
- To be proven by: tree equality.

**TS-537 — Array order is kept, including after removals**
- Refs: AC-023 · FR-019 · Tier: IT
- **Given** cases [C2, C9, C1] with D1 offences [O13, O11, O12] **When** saved and loaded **Then** [C2, C1]
  and [O13, O11, O12] in the response, the stored content and the load.
- Test: `SaveDraftIT.saveDraft_unorderedArrays_should_keepOrderAsSent`
- To be proven by: list equality at all three points.

#### Other fields and side effects

**TS-538 — Announced time: raw in `content`, the column only for strict `HH:mm`**
- Refs: AC-045 · FR-036 · ADR-001 · Tier: unit + IT
- **Given** `"10:45"` **Then** content `"10:45"`, column `10:45:00`, load returns `"10:45"`; **given**
  `"25:99"`, `"9:5"`, `"24:00"`, `" 10:4"`, `"10.45"` **then** 200, content holds the exact string,
  column `NULL`, load returns it unchanged; **given** none **then** no `announcedTime` key in content or
  response, column `NULL`. `AnnouncedTimes.parse` accepts only `^([01][0-9]|2[0-3]):[0-5][0-9]$`
  (`"09:05"` yes, `"9:05"` no, `"23:59"` yes).
- Test: `AnnouncedTimesTest.parse_eachValue_should_acceptOnlyStrictHhMm` (parameterised);
  `SaveDraftIT.saveDraft_announcedTime_should_keepRawAndTypeOnlyValidTimes` (parameterised)
- To be proven by: `JdbcTemplate` read of `announced_time` and `content->>'announcedTime'`; follow-up GET.

**TS-539 — Priority is optional**
- Refs: AC-044 · FR-035 · Tier: IT
- **Given** no `priority` **Then** 200, column `NULL`, no `priority` key on save response or load; **given**
  `URGENT` and `NON_URGENT` **then** stored and returned.
- Test: `SaveDraftIT.saveDraft_priority_should_beOptionalAndKept` (parameterised)
- To be proven by: column and JSON assertions.

**TS-540 — A save sends nothing**
- Refs: AC-022 · FR-018 · ADR-010 · Tier: IT
- **Given** any successful save **Then** `submission_email` has 0 rows; the schema has no outbox or task
  table (`information_schema.tables` holds only `submission`, `submission_email` and
  `flyway_schema_history`); WireMock received only usersgroups, hearing and reference data requests.
- Test: `SaveDraftIT.saveDraft_success_should_sendAndQueueNothing`
- To be proven by: row count, schema query, `WIREMOCK.getAllServeEvents()` path set. Reviewers also
  confirm no `cp-task-manager` dependency is added (§5 TS-806).

**TS-541 — Submitted rows never change**
- Refs: AC-021 · FR-017 · ADR-010 · Tier: IT
- **Given** seeded versions 1 and 2 `SUBMITTED` and a DRAFT based on version 2 **When** the draft is saved
  twice **Then** every column of both `SUBMITTED` rows is identical before and after.
- Test: `SaveDraftDormantIT.saveDraft_withSubmittedVersions_should_neverChangeThem`
- To be proven by: `support/SubmissionRows` full-row snapshots compared with `isEqualTo`.

**TS-542 — Save outcome metrics**
- Refs: design §17 · Tier: IT
- **Given** one created, one updated, one conflict, one rules-failed and one invalid save **Then**
  `unstructured_drafts.draft.saves{outcome=created|updated|conflict|rules_failed|invalid}` each +1.
- Test: `SaveDraftIT.saveDraft_eachOutcome_should_countIt`
- To be proven by: `MeterRegistry` counter reads before and after.

#### Concurrency

**TS-543 — Concurrent first saves: one 200, one 409, one row, no 500**
- Refs: AC-017 · FR-014 · ADR-010 · Tier: IT
- **Given** H1 on 2026-12-01 `NOT_STARTED` and a `@MockitoSpyBean SubmissionWriter` whose `save` waits on a
  two-party `CyclicBarrier` before calling the real method **When** the CPR user and the System user
  PUT B-MIN with `"0"` in parallel **Then** one 200 `ETag: "1"`, one 409 `DRAFT_CHANGED` with the
  winner's `updatedBy` and `updatedAt`; exactly one DRAFT row; no 500.
- Test: `ConcurrentSaveIT.saveDraft_twoFirstSavesAtOnce_should_admitOneAndRefuseOther`
- To be proven by: the barrier makes both requests pass every check before either writes; assert the
  status multiset `{200, 409}`, the 409's `updatedBy` = the 200's, row count 1.

**TS-544 — Concurrent later saves: one 200, one 409**
- Refs: AC-014 · FR-012 · ADR-010 · Tier: IT
- **Given** a seeded DRAFT `row_version` 4 and the same barrier **When** two saves with `"4"` run in
  parallel **Then** one 200 `ETag: "5"`, one 409; the row ends at `row_version` 5.
- Test: `ConcurrentSaveIT.saveDraft_twoLaterSavesAtOnce_should_admitOneAndRefuseOther`
- To be proven by: status multiset; `row_version` read. Either the in-transaction version comparison
  or Hibernate's `@Version` check refuses the loser; both must give 409 (TS-205 pins the `@Version`
  path on its own).

#### Dormant: first save after a submit (seeded `SUBMITTED` rows)

**TS-545 — First save after a submit starts a new draft on the same submission**
- Refs: AC-020 · FR-016 · ADR-010, ADR-013 · Tier: IT
- **Given** version 2 `SUBMITTED` (`row_version` 6), no DRAFT **When** B-MIN is saved with `"6"` **Then**
  a new DRAFT row with the same `submission_id`, `based_on_id` = version 2's `id`, `row_version` 7;
  response `ETag: "7"`, `basedOnVersion` 2, `latestVersion.version` 2; version 2's row unchanged.
- Test: `SaveDraftDormantIT.saveDraft_firstSaveAfterSubmit_should_startDraftFromLatestVersion`
- To be proven by: column reads and row snapshot.

**TS-546 — The version's retired reason is exempt and its wording copied**
- Refs: FR-032 · ADR-003, ADR-013 · Tier: IT (switch on)
- **Given** the switch on, version 2 (seeded) with `reason_for_use` `VOLUME_IN_COURTROOM` and wording W, and the list without `VOLUME_IN_COURTROOM`
  **When** saved with `VOLUME_IN_COURTROOM` and `"6"` **Then** 200; 0 reference data requests; the new row's
  `reason_for_use_text` W. The tree, priority and time are the request's.
- Test: `SaveDraftReasonsIT.saveDraft_firstSaveAfterSubmitWithVersionReason_should_copyWordingWithoutCall`
  (seeds through `support/SubmissionRows` like `SaveDraftDormantIT`; it needs the switch-on context)
- To be proven by: WireMock count; column reads.

**TS-547 — Stale `If-Match` against a submitted day is 409 with the latest version's saver**
- Refs: FR-012 · ADR-008 · Tier: IT
- **Given** version 2 (`row_version` 6) **When** saved with `"5"` and with `"0"` **Then** 409 with
  `updatedBy`/`updatedAt` of version 2; no new row.
- Test: `SaveDraftDormantIT.saveDraft_staleIfMatchOnSubmittedDay_should_answer409`
- To be proven by: status, body, row count.

**TS-548 — Concurrent first saves after a submit: one 409**
- Refs: FR-016 · ADR-010 · Tier: IT
- **Given** version 2 (`row_version` 6) and the barrier spy **When** two saves with `"6"` run at once
  **Then** `{200, 409}`; exactly one DRAFT for the `submission_id`.
- Test: `ConcurrentSaveIT.saveDraft_twoFirstSavesAfterSubmitAtOnce_should_admitOne`
- To be proven by: status multiset; row count (`ux_sub_one_draft_per_submission` and
  `ux_sub_one_draft_per_hearing_day` both apply).

**TS-549 — `StubControllersIT` moves `saveDraft` from 501 to 400; the other operations stay 501**
- Refs: FR-010 · ADR-013 · CLAUDE.md checklist 2 · Tier: IT
- **Given** the changed `StubControllersIT` **When** the CPR and System users PUT
  `{"cases":[],"applications":[]}` with `"0"` **Then** 400 (structure rule); the other user 403;
  `DELETE …/submission/draft` (discard), `POST`/`GET …/versions`, `GET …/versions/2` and both
  send-status reads still 501.
- Test: `StubControllersIT.saveDraft_by_each_user_should_answer_400_for_an_empty_tree_and_403_otherwise`;
  the existing `callCprOperation_by_each_user_should_answer_501_when_admitted_and_403_otherwise`
  with the GET and PUT rows removed; `callSendStatus_by_any_identified_user_should_answer_501` unchanged
- To be proven by: status assertions.

### Story 7 — Round trip and configuration
**Jira: [CRA-503](https://hmcts.atlassian.net/browse/CRA-503) (Story 7)**

All five steps run on H1, 2026-12-01, as the CPR user, with B-FULL. Each method drives the steps
before it **through the API** (no seeding), so each is independent and the chain is the proof.

**TS-701 — Round trip step 1: GET a new day**
- Refs: AC-001 · FR-002 · Tier: IT
- **Then** 200, `NOT_STARTED`, `draft` `{0, false, [], []}`, `ETag: "0"`, `rules.canEdit` true (and
  `{true, false, false}`).
- Test: `RoundTripIT.roundTrip_loadNewDay_should_answerNotStartedWithEtagZero`
- To be proven by: as TS-401.

**TS-702 — Round trip step 2: PUT with `If-Match: "0"`**
- Refs: AC-010 · FR-010, FR-013 · Tier: IT
- **Then** 200, `DRAFT`, `ETag: "1"`, `submissionId` set, `updatedBy` `1111…`.
- Test: `RoundTripIT.roundTrip_firstSaveWithIfMatchZero_should_createDraftWithEtagOne`
- To be proven by: response assertions.

**TS-703 — Round trip step 3: GET returns what was saved**
- Refs: AC-019, AC-031, AC-003 · FR-003, FR-007, FR-025 · Tier: IT
- **Then** 200, `ETag: "1"`; the `draft` (`reasonForUse`, `priority`, `announcedTime`, `cases`,
  `applications`, `draftVersion`, `updatedBy`, `updatedAt`) equals step 2's response `draft`
  exactly; URNs and names are the hearing's; `submissionId` equals step 2's.
- Test: `RoundTripIT.roundTrip_loadAfterSave_should_returnTheSavedTreeWithNamesFromHearing`
- To be proven by: JSON tree equality of the two `draft` nodes (Jackson `JsonNode.equals`), including
  `updatedAt` (TS-210's truncation makes them equal).

**TS-704 — Round trip step 4: PUT with `If-Match: "1"` and changed text**
- Refs: AC-018 · FR-015 · Tier: IT
- **Then** 200, `ETag: "2"`; a following GET shows the new O11 text and `ETag: "2"`.
- Test: `RoundTripIT.roundTrip_secondSaveWithIfMatchOne_should_answerEtagTwo`
- To be proven by: header and JSON-path assertions.

**TS-705 — Round trip step 5: PUT with the stale `If-Match: "1"`**
- Refs: AC-012 · FR-012 · ADR-008 · Tier: IT
- **Then** 409 `DRAFT_CHANGED` with `updatedBy`/`updatedAt` of step 4; the row stays at `row_version` 2
  with step 4's content.
- Test: `RoundTripIT.roundTrip_staleIfMatchOne_should_answer409DraftChanged`
- To be proven by: body, row snapshot.

**TS-706 — Round trip with filtering: the save response is what a load returns**
- Refs: AC-019 · FR-010 · design §8.2 S12 · Tier: IT
- **Given** B-FULL plus O99 under D1 **When** saved and loaded **Then** neither response has O99 and the
  two `draft` nodes are equal.
- Test: `RoundTripIT.roundTrip_saveWithItemNotInHearing_should_matchLaterLoad`
- To be proven by: `JsonNode` equality.

**TS-707 — Round trip when the hearing changes between calls**
- Refs: AC-007 · FR-007 · ADR-006 · Tier: IT
- **Given** B-FULL saved **When** the hearing variant without O12 is registered and the day loaded **Then**
  O12 is absent from the load, the row is unchanged; **when** the UI sends the same tree back with
  `"1"` **then** the stored content no longer has O12.
- Test: `RoundTripIT.roundTrip_hearingDropsOffenceBetweenCalls_should_filterOnLoadAndRemoveOnSave`
- To be proven by: response, row snapshot, stored content.

**TS-708 — Configuration binding and defaults**
- Refs: NFR-003, NFR-007 · design §15 · Tier: unit
- **Given** `ApplicationContextRunner` with `ClientsConfig` **Then** defaults are
  the gateway client's connect 2,000 / read 5,000 ms (`cqrs.client.*`, shared by hearing and
  reference data, ADR-011 as amended); `CP_UD_CQRS_READ_TIMEOUT_MS` style overrides bind; `reasons-validation-enabled` defaults **`false`** (ADR-003 as updated) and binds `true` when
  `CP_UD_REASONS_VALIDATION_ENABLED=true`.
- Test: `ClientsConfigTest.bind_withoutSystemUser_should_failStartup`;
  `ClientsConfigTest.bind_defaults_should_matchDesignTimeouts`;
  `ClientsConfigTest.bind_reasonsSwitch_should_defaultFalseAndAcceptTrue`
- To be proven by: `assertThat(context).hasFailed()` and property assertions.

**TS-709 — Container smoke: the admitted read answers 200**
- Refs: FR-001, NFR-008 · CLAUDE.md checklist 4 · Tier: smoke
- **Given** the compose stack with the new WireMock stubs and `UNSTRUCTUREDDRAFTS_SYSTEM_USER_ID` set for `app`
  **When** `scripts/container-smoke.sh` calls `GET /hearings/H1/2026-12-01/submission` as `1111…`
  **Then** 200 (was 501), and the unadmitted request is still 403.
- Test: `scripts/container-smoke.sh` (expectation changed from `501` to `200`; header comment updated)
- To be proven by: the "Container smoke" CI job and a local run. Optionally also grep the body for
  `"submissionStatus":"NOT_STARTED"` (the smoke database is always fresh).

---

## 4. Non-functional checks

**TS-801 — Logs never contain result text, wording, titles, names, URNs or reason wording**
- Refs: NFR-001, AC-030 · FR-024 · design §12, §17 · Tier: IT
- **Given** `SaveDraftIT`, `SaveDraftReasonsIT` and `GetSubmissionIT` with `@ExtendWith(OutputCaptureExtension.class)`
  **When** they run a successful save, a save with removals, a 400 with a marker in a wrongly typed
  field, a 422, a 409, a hearing 500 whose body is `SYNTH-HEARING-ERROR-BODY`, a reference data
  failure and a forced 500 **Then** the captured output contains none of: every `SYNTH-` marker,
  `Alexa`, `SYNTHETICA`, `Synthetic Widgets`, `TESTURN0001`, `TESTPAR0002`, `Forged NAME`, any
  `reasonText` from the reference data fixture (the reference data outcomes run in
  `SaveDraftReasonsIT`).
- Test: `SaveDraftIT.saveDraft_anyOutcome_should_logNoPersonalOrResultData` (parameterised over
  outcomes); `SaveDraftReasonsIT.saveDraft_anyReasonOutcome_should_logNoPersonalOrResultData`;
  `GetSubmissionIT.getSubmission_anyOutcome_should_logNoPersonalOrResultData`
- To be proven by: `CapturedOutput.getAll()` does-not-contain assertions. Also assert the logger
  `org.hibernate.orm.jdbc.bind` is not TRACE-enabled in the test context (it would print `content`).

**TS-802 — Exactly one hearing call per load and per save**
- Refs: NFR-002, AC-024 · FR-020 · Tier: IT
- **Given** every IT scenario that reaches the hearing call **Then** `verify(exactly(1), …)` on the
  hearing path with the caller's `CJSCPPUID`; and `exactly(0)` for 401, 403 (filter), 428 and 400.
- Test: built into each IT through `support` helper `assertHearingCalls(n, user)`; named instances
  TS-401, TS-410, TS-509, TS-511, TS-103, TS-515
- To be proven by: the helper; no separate class.

**TS-803 — Reference data: none on load, at most one per save**
- Refs: NFR-002 · Tier: IT
- **Given** every load scenario **Then** 0 reference data requests; every save in the default context
  (switch off) **then** 0; every save in `SaveDraftReasonsIT` **then** 0 or 1.
- Test: as TS-802 (`assertReferenceDataCalls(n)`); named instances TS-401, TS-602, TS-604, TS-611
- To be proven by: the helper.

**TS-804 — No database connection is held during the hearing call**
- Refs: NFR-002 · design §2, §13 · Tier: IT + unit
- **Given** `ConnectionUsageIT` with the hearing read timeout raised to 3,000 ms and a per-test H1
  variant delayed 1,500 ms **When** a save of B-MIN is in flight **Then**, polled every 100 ms during the
  delay, `HikariDataSource.getHikariPoolMXBean().getActiveConnections()` is 0; **and** with
  `spring.datasource.hikari.maximum-pool-size=1` and `connection-timeout=250` a concurrent GET of
  another day (fast hearing answer) completes 200 while the first request is still waiting on hearing.
  **And** (unit) `SubmissionService` carries no `@Transactional` on the class or any method.
- Test: `ConnectionUsageIT.saveDraft_duringHearingCall_should_holdNoConnection`;
  `ConnectionUsageIT.getSubmission_whileAnotherRequestWaitsOnHearing_should_getAConnection`;
  `SubmissionServiceTest.class_should_notBeTransactional`
- To be proven by: the MXBean poll (Awaitility-style loop, no foreground sleep beyond the poll
  interval), the pool-of-one race, and reflection over `SubmissionService` annotations. If the
  MXBean poll proves flaky in CI, keep the pool-of-one test and the reflection test, and say so in
  the class Javadoc.

**TS-805 — Coverage ratchet holds**
- Refs: NFR-009 · CLAUDE.md · Tier: gate
- **Given** the full change **When** `./gradlew jacocoTestReport check` runs **Then**
  `jacocoTestCoverageVerification` passes at ≥ 0.90 line and ≥ 0.90 branch; the thresholds in
  `gradle/github/test.gradle` are unchanged or raised; no new exclusion beyond `Application` and
  `config/**` (so `clients/config`, `http`, `services`, `util` are all measured).
- Test: CI "Coverage ratchet guard" step and the JaCoCo gate
- To be proven by: CI green and a diff of `test.gradle` showing no lowered value.

**TS-806 — Build gates and dependency review**
- Refs: NFR-009 · ADR-010, ADR-011 · Tier: gate
- **Given** the change **When** `./gradlew build` runs **Then** compile with `-Werror`, PMD main and test,
  Checkstyle main and test all pass with no new suppression; test names follow
  `{action}_{scenario}_should_{expectation}`; `gradle/libs.versions.toml` gains `httpclient5` only, and
  no `cp-task-manager` or Service Bus dependency.
- Test: CI build; reviewer check of the dependency diff
- To be proven by: CI green; review sign-off.

**TS-807 — Synthetic data only**
- Refs: CLAUDE.md Security Rules · Tier: review
- **Given** the new fixtures and tests **Then** every ID, name, URN, wording and text is synthetic (as
  §2); no real court, hearing, user or reason wording beyond the LLD's published reason codes.
- Test: secrets scanner and reviewer sign-off
- To be proven by: CI secret scan; review.

**TS-808 — Audit, routes, rules and contract unchanged**
- Refs: NFR-005, FR-040 · Tier: IT (regression)
- **Given** the change **Then** `AuditConfigurationIT`, `AuthorisationIT` (401, 403, 406 for a vendor
  media type), `ApiContractTest` (eight operations) and `ActionHeaderFilterTest` pass unmodified.
- Test: the existing classes, run as regression
- To be proven by: green runs with an empty diff on those files.

---

## 5. Traceability — every acceptance criterion to at least one scenario

| AC | Scenario(s) | Primary tier | Note |
|---|---|---|---|
| AC-001 | TS-401, TS-701, TS-412 | IT | |
| AC-002 | TS-402 | IT | |
| AC-003 | TS-403, TS-703 | IT | |
| AC-004 | TS-414, TS-209 | IT | dormant, seeded rows |
| AC-005 | TS-415, TS-413, TS-209 | IT | dormant |
| AC-006 | TS-401, TS-403, TS-413 | IT | |
| AC-007 | TS-404, TS-321, TS-707 | IT | |
| AC-008 | TS-412, TS-401, TS-403, TS-414 | unit | |
| AC-009 | TS-406, TS-311 | IT | ADR-004 (i) |
| AC-010 | TS-501, TS-702, TS-203, TS-502 | IT | |
| AC-011 | TS-103, TS-104, TS-101 | IT | |
| AC-012 | TS-511, TS-705, TS-516 | IT | |
| AC-013 | TS-512, TS-105 | IT | |
| AC-014 | TS-544, TS-205 | IT | |
| AC-015 | TS-505, TS-310 | IT | ADR-007 |
| AC-016 | TS-507, TS-508, TS-303 | IT | ADR-004 |
| AC-017 | TS-543, TS-206 | IT | |
| AC-018 | TS-510, TS-704, TS-204 | IT | |
| AC-019 | TS-703, TS-706, TS-210 | IT | |
| AC-020 | TS-545 | IT | dormant |
| AC-021 | TS-541, TS-208 | IT | |
| AC-022 | TS-540 | IT | outbox/task absence proven by schema query and dependency review (TS-806) |
| AC-023 | TS-537, TS-333, TS-202 | IT | |
| AC-024 | TS-301, TS-306, TS-307, TS-410, TS-509, TS-802 | client | |
| AC-025 | TS-322, TS-531, TS-314 | unit | |
| AC-026 | TS-323, TS-531 | unit | |
| AC-027 | TS-321, TS-531 | unit | |
| AC-028 | TS-326, TS-531 | unit | |
| AC-029 | TS-327, TS-531 | unit | |
| AC-030 | TS-334, TS-532, TS-801 | IT | |
| AC-031 | TS-533, TS-405, TS-313 | IT | |
| AC-032 | TS-534 | IT | |
| AC-033 | TS-304, TS-409, TS-509, TS-514 | IT | |
| AC-034 | TS-305, TS-307, TS-410, TS-509, TS-708 | IT | "about 6 s" proven as lowered IT timeout + 5 s default binding |
| AC-035 | TS-526, TS-527, TS-416 | IT | unknown property ignored per ADR-012 |
| AC-036 | TS-529, TS-515 | unit | |
| AC-037 | TS-521, TS-517 | IT | |
| AC-038 | TS-601 | IT | |
| AC-039 | TS-603, TS-610 | IT | |
| AC-040 | TS-604 | IT | |
| AC-041 | TS-605 | IT | |
| AC-042 | TS-609, TS-610 | IT | |
| AC-043 | TS-517, TS-110, TS-516 | IT | |
| AC-044 | TS-539 | IT | |
| AC-045 | TS-538 | IT | behaviour on load fixed by ADR-001 (raw string returned) |
| AC-046 | TS-501, TS-202, TS-201 | IT | |
| AC-047 | TS-106, TS-107, TS-103, every error IT via `ProblemAssertions` | unit | |
| AC-048 | TS-401, TS-109 | IT | |
| AC-049 | TS-112 | IT | |
| AC-050 | TS-408 | IT | ADR-004 (ii) |

**No acceptance criterion is without a scenario.** Story AC9 is UI only and has no backend test;
the story has no AC4 (OQ-023).

ADRs to scenarios: ADR-001 TS-538, TS-202 · ADR-002 TS-412, TS-401, TS-403, TS-406, TS-407, TS-411,
TS-530 · ADR-003 TS-601 to TS-612, TS-546 · ADR-004 TS-303, TS-311, TS-406 to TS-410, TS-507,
TS-508 · ADR-005 TS-312, TS-501 to TS-504 · ADR-006 TS-314, TS-320 to TS-334, TS-530 to TS-537 ·
ADR-007 TS-310, TS-411, TS-505, TS-506 · ADR-008 TS-101, TS-103 to TS-105, TS-511 to TS-520 ·
ADR-009 TS-521 to TS-523 · ADR-010 TS-203 to TS-208, TS-543, TS-544, TS-548 · ADR-011 TS-301,
TS-305 to TS-308, TS-610 · ADR-012 TS-302, TS-524, TS-526 to TS-528, TS-533, TS-536 · ADR-013
TS-418, TS-545 to TS-549.

---

## 6. Coverage summary — planned, not achieved

| Tier | Scenarios (primary tier = first tier named on the scenario) | Count |
|---|---|---|
| unit | TS-101, 102, 106–111, 203, 211, 212, 308, 310–315, 320–334, 412, 413, 417, 418, 520–523, 529, 538, 601, 604, 606, 608, 708 | 48 |
| client (WireMock, no context) | TS-301–307, 309, 610 | 9 |
| IT, default context (switch off) | TS-103–105, 112, 201, 202, 204–210, 401–411, 414–416, 419, 501–517, 524–528, 530–537, 539–545, 547–549, 607, 701–707, 801–804, 808 | 81 |
| IT, `SaveDraftReasonsIT` (switch on) | TS-518, 519, 546, 602, 603, 605, 609, 611, 612 (plus the switch-on halves of TS-508, TS-601, TS-604, TS-801) | 9 |
| smoke | TS-709 | 1 |
| gate / review | TS-805–807 | 3 |
| **Total** | | **151** |

Several scenarios are proven at two tiers ("unit + IT"): TS-107, TS-203, TS-308, TS-412, TS-521,
TS-523, TS-527, TS-529, TS-538, TS-601, TS-604, TS-607, TS-804; each is counted once, at its
primary tier. Counts are of scenarios; parameterised tests add more executed cases.

**Tier notes**
- The hearing check algorithm is proven mainly at the unit tier (`HearingCheckServiceTest`, pure
  function); the IT rows (TS-531 to TS-537) prove it is wired into save and load and that the stored
  and returned trees agree.
- Concurrency is proven at two levels: deterministic races through the HTTP API with a barrier spy
  (TS-543, TS-544, TS-548), and the `@Version` and unique-index mechanics alone (TS-205 to TS-207).
- Dormant behaviour (`SUBMITTED`, `latestVersion`, first save after submit) is proven only against
  rows seeded by `support/SubmissionRows`; it becomes reachable through the API with the submit
  ticket, which should then add API-driven versions of TS-414, TS-415 and TS-545.

---

## 7. Open points carried into implementation

- **OP-1 — Resolved (2026-12-23, requester): the dependency failure wins** (TS-519). ADR-008 says every rule
  is evaluated so one 422 lists everything, but not what happens when the reason check itself cannot
  run. The spec pins 502/503 (the dependency failure wins, as design §8.2 implies by throwing).
  Confirm with the team before Stage 5; if the 422 should win, TS-519 flips.
- **OP-2 — Resolved (2026-12-23).** Design §16 now lists the four extra fixtures and H1's shape.
- **OP-3 — Resolved (2026-12-23, requester): I/O failures map to 503.** Design §6.4 names timeouts and refused connections;
  `EMPTY_RESPONSE` and connection reset surface as the same `ResourceAccessException`, so TS-306 and
  TS-410 expect 503 `HEARING_UNAVAILABLE`.
- **OP-4 — Resolved.** LLD §5.1 has four CRA-485 entries and no `TESTING`; AC-040 uses `VOLUME_IN_COURTROOM` (code 4) as the retirable code.
- **OP-5 — Resolved.** CDKS `CorrelationIds.sanitise` returns `null` for a blank, over-long or illegal value (it drops it, logging a WARN), so TS-308's "not forwarded" matches CDKS.
- **OP-6 — Resolved.** `ActionRoute` matches path segments with `[^/]+`, so a non-UUID `hearingId` or bad `hearingDay` still matches the `get-submission` route, gets its action and passes the rules; binding then answers 400 `INVALID_REQUEST` (TS-416).
- **OP-7 — Withdrawn.** CLAUDE.md on `main` already matches `V1001` (PR #13); the specs target `V1001` and the service-level guarantee (TS-208, TS-541).
- **OP-9 — Resolved.** Design §15 and §22 now show the default `false`; Flux sets `true` only where TC-8 is live, and until then `reason_for_use_text` stays `NULL` on drafts (submit re-reads it).
- **OP-8 — OQ-026** (missing arrays bind as empty). TS-528 pins today's behaviour; it flips if the
  contract 0.0.4 generator stops defaulting the lists.
- **Sequencing.** Story 2's spike (Hibernate JSON mapper under Boot 4 / Jackson 3) comes before
  TS-202; the round-trip ITs (Story 7) cannot pass until Stories 1 to 6 are in.

**Present this file list and coverage summary for review. Do not start implementation until the
test specifications are approved.**
