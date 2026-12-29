# service-cp-crime-hearing-results-unstructured-drafts

Unstructured drafts for magistrates' hearing results (CRA-216, "CPR tool replacement –
Magistrates"). Legal advisers type free-text results per offence and application for one hearing
sitting day, save them as a draft, and send them to the courthouse admin inbox as numbered
versions. The only caller is the hearing UI, through the IDAM gateway.

**Current state: `getSubmission` (CRA-499) and `saveDraft` (CRA-501, CRA-502) implemented; Story 7 (CRA-503) next.** Build,
security, audit, observability, CI/CD, the Postgres data model (Flyway `V1001`: `submission` and
`submission_email`, LLD section 2) and the API contract 0.0.3 are in place. All eight operations
are routed and authorised (CRA-475); `getSubmission` loads the day (reads the hearing as the user,
then the day, leaves out what the hearing no longer holds, writes nothing); `saveDraft` saves it
(structure rules, the hearing as the user, If-Match, all 422 rules together, the hearing check, one
write; a day with only submitted versions starts a new draft from the latest, dormant until submit
ships); the other six still answer 501. Underneath: RFC 9457 problem details and error mapping (CRA-495), the JPA entities,
repositories and read/write services (CRA-496), the hearing client (CRA-497) and the hearing check
(CRA-498).

## Programme
Crime Common Platform (CPP) — Modern by Default (MbD). Code owners: `@hmcts/cp-court-hearing`.
Jira: CRA-216 (programme), CRA-451 (API contract), CRA-475 (stub controllers).

## Key Documentation
| Document | Where |
|---|---|
| **Design (authoritative)** | Confluence: "CRA-CPR Tool Replacement – Low-Level Design" (LLD). Data model (section 2), API (3), workflows (4), non-functional (8), infrastructure (9). Link it, do not copy it into this repo |
| REST contract | `hmcts/api-cp-crime-hearing-results-unstructured-drafts`, `src/main/resources/openapi/openapi-spec.yml` — the source of truth for paths, payloads and error codes |
| CRA-422 design (getSubmission, saveDraft) | `docs/pipeline/CRA-422-capture-free-text-results/` (requirements, design, stories with the Jira sub-tickets CRA-495 to CRA-503, test specs) and `docs/pipeline/adrs/CRA-422-capture-free-text-results.md` (ADR-001 to ADR-013). Keep them in step when an implementation differs |
| How this service consumes the contract | `docs/api-contract.md`: imported version, operations with their LLD actions and permissions, build notes, upgrade steps |

## Stack
- Spring Boot 4.2, Java 25 toolchain, **Gradle (wrapper) — never Maven**
- Package: `uk.gov.hmcts.cp.unstructureddrafts`
- Context path `/unstructured-drafts`; port 4550
- Auth: `cp-auth-rules-filter` (Drools rules under `src/main/resources/acl/*.drl`) plus
  `ActionHeaderFilter`, which sets `CPP-ACTION` from `ActionRoute.ROUTES`; `CJSCPPUID` is required
  on every business request
- Database: PostgreSQL 17 + Flyway + Spring Data JPA (`ddl-auto: validate`). Database and user are
  `unstructured_drafts`; tables in the `public` schema; local compose `db` on `localhost:55433`
- API contract: `uk.gov.hmcts.cp:api-cp-crime-hearing-results-unstructured-drafts` 0.0.3 as
  `apiSpec` (see Contract Rule)
- Audit: `cp-audit-filter-springboot` (Artemis), off unless `CP_UD_AUDIT_ENABLED=true`; it reads the
  contract's `openapi/openapi-spec.yml` from the classpath. Enabling it in an environment also needs
  the `CP_UD_ARTEMIS_*` broker settings
- Outbound calls (as CDKS): Apache HttpClient 5 with automatic retries off and a pool per client
  (the connect timeout is a pool setting; sizes in `cqrs.client.pool.*`), `http/RestClientFactoryConfig` (the factory bean closes
  its clients on shutdown), one `cqrsRestClient` (static `RestClient.builder()`), client
  settings `cqrs.client.*` in `src/main/resources/application-clients.yml` (imported by
  `application.yaml`); the caller's `CPPCLIENTCORRELATIONID` is copied when safe
- Planned per the LLD, not added yet: `cp-task-manager` (background tasks and outbox) and the Azure
  SDK for Service Bus with managed identity
- Observability: actuator (health probes, info, prometheus), OpenTelemetry, JSON logging
  (logstash encoder), Application Insights agent config in `lib/applicationinsights.json`
- Tests: JUnit 5, AssertJ, MockMvc, WireMock (`docker/wiremock` stubs the CP context APIs),
  Testcontainers Postgres 17 — every `@SpringBootTest` must `@Import(PostgresTestConfiguration.class)`
- Provenance: created from `hmcts/service-hmcts-crime-springboot-template`, aligned with the
  reference service `hmcts/service-cp-crime-hearing-bulk-resulting`. **Never scaffold from
  scratch or with Spring Initializr** — estate conventions come from the template.

## Layout
| Path | What |
|---|---|
| `build.gradle`, `settings.gradle`, `gradle.properties` | Build entry; `projectVersion` feeds non-release artefact versions |
| `gradle/libs.versions.toml` | **All** dependency and plugin versions (Dependabot reads it) |
| `gradle/dependencies/*.gradle` | Shared dependency sets (java-core, spring-core, spring-db) |
| `gradle/github/*.gradle` | Toolchain, repositories/publishing, PMD, Checkstyle, tests + coverage gate, jar |
| `gradle/apispec-validation.gradle` | `validateApiSpecVersions` (release gate) |
| `config/checkstyle/` | Google checks + test-only suppressions |
| `.github/pmd-ruleset.xml`, `.github/pmd-test-ruleset.xml` | PMD rules for main and test |
| `.github/rulesets/*.json` | Record of the live `main` rulesets (GitHub does not read them): `main-review` (1 approval, bypassable when merging a PR) and `main-branch-protection` (required checks, up to date, no bypass). After editing one, apply it with `gh api -X PUT repos/<repo>/rulesets/<id> --input <file>` |
| `src/main/resources/acl/` | Authorisation rules |
| `controllers/` | `SubmissionController`, `VersionsController`, `SendStatusController`: implement the generated interfaces (`getSubmission` and `saveDraft` implemented; the rest 501); `GlobalExceptionHandler` answers every error as a contract problem (`application/problem+json`) |
| `exception/` | The exceptions services and utilities throw; `GlobalExceptionHandler` maps them to status and code |
| `domain/`, `domain/content/`, `repo/` | JPA entities `Submission` (`@Version` on `row_version`, jsonb `content` as the records in `domain/content`) and `SubmissionEmail`, and their repositories |
| `services/` | `SubmissionService` (orchestrates each operation, no transaction; `load`, `save`), `DraftStructureValidator` (400), `DraftRulesValidator` (422), `AnnouncedTimes`, `mapper/DraftContentMapper` (the request as stored content), `mapper/SubmissionStateMapper` (MapStruct, as CDKS: the response and its rules, URNs and names from the hearing), `SubmissionQueryService` (read-only transaction), `SubmissionWriter` (one write transaction, 409 on conflict), `ReasonForUseService` (placeholder, CRA-500: `REASON_REQUIRED` only until the reasons requirements are agreed), `DayState`, `HearingCheckService` (`hearing(…)` reads the hearing as the user, called before the database; `check(…)` removes what the hearing does not hold, logs IDs only) |
| `clients/`, `http/` | CP context API clients as CDKS: `clients/common/CQRSClientProperties`, `clients/config/ClientsConfig` (beans registered once), `clients/hearing/` (`HearingClient`, DTO subset `HearingResponse`, `HearingSnapshot`, `HearingDtoMapper`); the HTTP stack and correlation interceptor |
| `controllers/accesscontrol/PermissionConstants` | The usersgroups permission and group names the rules check |
| `src/main/resources/db/migration/` | Flyway migrations (`V<n>__<description>.sql`) |
| `docs/api-contract.md` | The imported API contract: version, operations with LLD actions and permissions, upgrade steps |
| `Dockerfile` | The one image definition, used by local compose, the GitHub image build and ADO. Do not add a second (test-only) Dockerfile unless the local stack needs something that must never ship |
| `docker/`, `docker-compose.yml`, `scripts/container-smoke.sh` | Entrypoint and WireMock stubs, local stack (`db`, `wiremock`, `app`), smoke gate |

## Contract Rule
The REST contract is owned by `hmcts/api-cp-crime-hearing-results-unstructured-drafts` and
imported as `apiSpec libs.api.unstructureddrafts` (version `api-unstructureddrafts` in
`gradle/libs.versions.toml`, currently 0.0.3). Generated interfaces `SubmissionApi`, `VersionsApi`
and `SendStatusApi` in `uk.gov.hmcts.cp.unstructureddrafts.openapi.api`, models in `.model`.
- **Implement the generated interfaces** — never hand-write a controller signature or model the
  contract defines.
- Contract changes are made in the api repo first, released, then picked up here by bumping the
  version. Release builds reject draft `X.Y.Z-<sha>` api versions (`validateApiSpecVersions`).
- `ApiContractTest` pins the eight operations (LLD 3.2). When a contract change moves one, update the
  test, `ActionRoute.ROUTES` and the Drools rule together.
- Each interface has one controller. Implement an operation by overriding its method there; an
  operation not yet overridden answers the generated 501.
- Keep the contract build workarounds in `build.gradle` (generator excluded, Swagger annotations
  `compileOnly`) until a contract release fixes them; see `docs/api-contract.md`.

## Database Rules
- Flyway owns the schema. Never change a migration once it is on `main`; add a new one
  (`V1002__…` next). The one exception so far: the original V1000–V1002 were merged into
  `V1001__submission_and_submission_email.sql` while they had only reached STE, whose database
  was reset for it.
- The data model is the LLD's (section 2), in `public`: `submission` (one row per draft or
  version; `content` jsonb; `announced_time` TIME; `reason_for_use` code and
  `reason_for_use_text` wording, frozen on submit) and `submission_email` (one row per submitted
  version). Keep its database rules: partial unique indexes for one DRAFT per
  (`hearing_id`, `hearing_day`) and per `submission_id`; unique (`submission_id`,
  `submission_version`), the FK target of `submission_email`, and unique (`hearing_id`,
  `hearing_day`, `submission_version`), which also serves the hearing send status; the
  DRAFT/SUBMITTED `submission_version` check; lookup indexes on `submission_id` and on
  (`hearing_id`, `hearing_day`, `submission_id`).
- A SUBMITTED row is never updated. The service enforces it, not the database: every update is
  conditional on `status = 'DRAFT'` and the expected `row_version` (409 DRAFT_CHANGED otherwise).
- Map jsonb with `@JdbcTypeCode(SqlTypes.JSON)`. Link the two tables by plain columns, not a JPA
  relationship.
- The outbox and task tables belong to cp-task-manager, not to these migrations.
- Store users by user ID only; never names or email addresses.

## Authorisation
- The CPR operations admit the "Send results to admin (CPR)" permission, usersgroups
  `{"object":"results to admin (CPR)","action":"Send"}` (loaded through SDP;
  `PermissionConstants.accessToUdsPermissions()`), or the `System Users` group. The two
  send-status reads admit any request with a `CJSCPPUID` (no usersgroups check). Rules reference
  `PermissionConstants`, never a literal permission JSON.
- WireMock users in `docker/wiremock` (used by the ITs and local compose): `1111…` holds the CPR
  permission, `2222…` is in System Users, any other `CJSCPPUID` has no permissions.
- WireMock hearing `7f1c2a4e-0000-4000-8000-000000000001` (`hearing-magistrates.json`) is a real SIT
  `hearing.get.hearing` answer with every personal value replaced by a synthetic one (names, dates of
  birth, addresses, email, arrest summons number, URNs, wording); `support/HearingFixture` names its
  IDs. Scrub any new sample the same way before it is committed.

## Implementing an operation (checklist)
The route, rule and 501 stub of every contract operation already exist (CRA-475).
1. Override the generated method in its controller (operations, actions and permissions in
   `docs/api-contract.md`).
2. Unit tests, and change its case in `StubControllersIT` from 501 to the real outcome (or move it
   to the operation's own `*IT`, importing `PostgresTestConfiguration`).
3. A new or moved operation (contract change) needs its `ActionRoute`, Drools rule (permission from
   `PermissionConstants`, confirmed against usersgroups static data) and `ApiContractTest` entry
   together.
4. `scripts/container-smoke.sh` checks `getSubmission` answers 200 for the CPR user; keep it on a
   read that needs no seeded data.

## Security Rules
- Never commit internal hostnames, keys, connection strings, tokens, credentials, people's names
  or email addresses, personal data or production hearing data. Test fixtures are synthetic.
- Environment-specific values are environment-variable placeholders; secrets come from Azure Key
  Vault via the CSI driver with workload identity.
- Do not add a vendor (`application/vnd.*`) media type to any endpoint: `ActionHeaderFilter`
  refuses them so callers cannot pick the authorisation action.

## Build & Test
```bash
./gradlew build                    # compile (-Werror) + tests + PMD + Checkstyle + coverage gate
./gradlew jacocoTestReport check   # what CI runs
./gradlew test                     # unit and *IT tests
./gradlew pmdMain pmdTest          # PMD alone
./gradlew checkstyleMain checkstyleTest
./scripts/container-smoke.sh       # image builds, becomes ready, refuses unadmitted requests
./gradlew bootRun                  # run locally (start `docker compose up -d db wiremock` first)
```

Docker must be running for the tests (Testcontainers). There is one compose file, at the repo
root. Full local stack:
```bash
docker compose down --volumes      # also wipes the local database
./gradlew clean build
docker compose build app
docker compose up -d
curl http://localhost:4550/unstructured-drafts/actuator/health/readiness
```
Local database: `localhost:55433`, database, user and password `unstructured_drafts`, schema
`public`. Change the schema only through a new Flyway migration, never by hand.

## Conventions
- Conventional Commits. Branches: `feat/…`, `fix/…`, `chore/…`, or `team/**` for shared team
  branches (they get their own artefact versions).
- Test method names: `{action}_{scenario}_should_{expectation}` (underscores allowed in tests only).
- Imports: Google style (static group first, then one ASCII-sorted group); no wildcard imports.
- `final` parameters and locals in main code (PMD); constructor injection.
- British English in docs, comments and log messages.
- Never log a request or response body, result text, names or URNs: log IDs, codes, outcomes and
  counts. Content records override `toString()` to print IDs only; exceptions built from an HTTP
  error carry no cause (its message can quote the body).
- Environment keys the service reads start with `CP_UD_` (platform DevOps rule) and must match the
  names set in `cpp-flux-config` (`apps/base/services/unstructured-drafts-service/` and the stack
  overlays, e.g. `apps/overlays/stacks/ste-29/`). Standard Spring and platform keys (`SERVER_*`,
  `OTEL_*`, `APPLICATIONINSIGHTS_CONNECTION_STRING`) keep their own names.
- Coverage thresholds in `gradle/github/test.gradle` are a ratchet: raise them, never lower them
  (CI fails a PR that lowers one).
- Workflow actions use their major version tag (`@v7`), as the team agreed; actions still at 0.x
  publish no `v0` tag, so they use their full version (`@v0.36.0`). Dependabot raises updates.

## Deployment
GitHub Actions → ADO pipeline 460 → ACR → shared `springboot-app` Helm chart. Deployment wiring
(Helm values, identity, network policy) lives in the infrastructure repos, not here. Pushes to
`main` trigger a deploy, so never merge a change that needs configuration the environments do not
have yet. The service needs its database at start-up: the `unstructured_drafts` database and user
and the `CP_UD_DATASOURCE_*` settings must exist in an environment before this service deploys there.
The LLD expects managed identity (no database password) when deployed; that needs the Azure
passwordless JDBC support, not yet added.
