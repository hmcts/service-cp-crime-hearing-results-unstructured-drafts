# service-cp-crime-hearing-results-unstructured-drafts

Unstructured drafts for magistrates' hearing results (CRA-216, "CPR tool replacement –
Magistrates"). Legal advisers type free-text results per offence and application for one hearing
sitting day, save them as a draft, and send them to the courthouse admin inbox as numbered
versions. The only caller is the hearing UI, through the IDAM gateway.

**Current state: service foundation only.** Build, security, audit, observability and CI/CD are in
place; no business endpoint exists yet.

## Programme
Crime Common Platform (CPP) — Modern by Default (MbD). Code owners: `@hmcts/cp-court-hearing`.
Jira: CRA-216 (programme), CRA-451 (API contract).

## Stack
- Spring Boot 4.2, Java 25 toolchain, **Gradle (wrapper) — never Maven**
- Package: `uk.gov.hmcts.cp.unstructureddrafts`
- Context path `/unstructured-drafts`; port 4550
- Auth: `cp-auth-rules-filter` (Drools rules under `src/main/resources/acl/*.drl`) plus
  `ActionHeaderFilter`, which sets `CPP-ACTION` from `ActionRoute.ROUTES`; `CJSCPPUID` is required
  on every business request
- Audit: `cp-audit-filter-springboot` (Artemis), off unless `AUDIT_ENABLED=true`
- Observability: actuator (health probes, info, prometheus), OpenTelemetry, JSON logging
  (logstash encoder), Application Insights agent config in `lib/applicationinsights.json`
- Tests: JUnit 5, AssertJ, MockMvc, WireMock (`docker/wiremock` stubs the CP context APIs)
- Provenance: created from `hmcts/service-hmcts-crime-springboot-template`, aligned with the
  reference service `hmcts/service-cp-crime-hearing-bulk-resulting`. **Never scaffold from
  scratch or with Spring Initializr** — estate conventions come from the template.

## Layout
| Path | What |
|---|---|
| `build.gradle`, `settings.gradle`, `gradle.properties` | Build entry; `projectVersion` feeds non-release artefact versions |
| `gradle/libs.versions.toml` | **All** dependency and plugin versions (Dependabot reads it) |
| `gradle/dependencies/*.gradle` | Shared dependency sets (java-core, spring-core) |
| `gradle/github/*.gradle` | Toolchain, repositories/publishing, PMD, Checkstyle, tests + coverage gate, jar |
| `gradle/apispec-validation.gradle` | `validateApiSpecVersions` (release gate) |
| `config/checkstyle/` | Google checks + test-only suppressions |
| `.github/pmd-ruleset.xml`, `.github/pmd-test-ruleset.xml` | PMD rules for main and test |
| `src/main/resources/acl/` | Authorisation rules |
| `docker/`, `docker-compose.yml`, `scripts/container-smoke.sh` | Image entrypoint, local stack, smoke gate |

## Contract Rule
The REST contract is owned by `hmcts/api-cp-crime-hearing-results-unstructured-drafts`
(generated interfaces `uk.gov.hmcts.cp.unstructureddrafts.openapi.api` / `.model`). Once it has a
release, add it to `gradle/libs.versions.toml` and to `build.gradle` as `apiSpec`, and **implement
the generated interfaces** — never hand-write a controller signature or model the contract
defines. Contract changes are made in the api repo first, released, then picked up here. Release
builds reject draft `X.Y.Z-<sha>` api versions.

## Adding an endpoint (checklist)
1. Implement the generated interface method.
2. Add its `ActionRoute` (methods + whole-path pattern + action name) to `ActionRoute.ROUTES`.
3. Add the Drools rule admitting that action to `src/main/resources/acl/`, with the usersgroups
   permission confirmed against usersgroups static data.
4. Unit tests plus an `*IT` through the real filter chain (401 / 403 / admitted).
5. When the first endpoint lands, replace the 403 check in `scripts/container-smoke.sh` with an
   authorised read.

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
./gradlew bootRun                  # run locally (start `docker compose up -d wiremock` first)
```

## Conventions
- Conventional Commits. Branches: `feat/…`, `fix/…`, `chore/…`, or `team/**` for shared team
  branches (they get their own artefact versions).
- Test method names: `{action}_{scenario}_should_{expectation}` (underscores allowed in tests only).
- Imports: Google style (static group first, then one ASCII-sorted group); no wildcard imports.
- `final` parameters and locals in main code (PMD); constructor injection.
- British English in docs, comments and log messages.
- Coverage thresholds in `gradle/github/test.gradle` are a ratchet: raise them, never lower them
  (CI fails a PR that lowers one).
- Workflow actions are pinned to full commit SHAs with the tag in a comment.

## Deployment
GitHub Actions → ADO pipeline 460 → ACR → shared `springboot-app` Helm chart. Deployment wiring
(Helm values, identity, network policy) lives in the infrastructure repos, not here. Pushes to
`main` trigger a deploy, so never merge a change that needs configuration the environments do not
have yet (for example a datasource or enabling audit before the broker settings exist).
