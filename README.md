# service-cp-crime-hearing-results-unstructured-drafts

Unstructured drafts service for the Crime Common Platform (CRA-216, "CPR tool replacement –
Magistrates"). Magistrates' legal advisers type free-text results per offence and application for
one hearing sitting day, save them as a draft, and send them to the courthouse admin inbox as
numbered versions.

> **Status: first operation implemented.** The repository has the HMCTS Spring Boot build,
> security, audit, observability and CI/CD baseline, and imports API contract 0.0.3. All eight
> contract operations are routed and authorised (CRA-475). `getSubmission` is implemented
> (CRA-499); the other seven answer 501 Not Implemented until their behaviour lands.

The REST contract lives in
[api-cp-crime-hearing-results-unstructured-drafts](https://github.com/hmcts/api-cp-crime-hearing-results-unstructured-drafts).
This service consumes release 0.0.3 through the `apiSpec` Gradle configuration and will implement
its generated interfaces (`uk.gov.hmcts.cp.unstructureddrafts.openapi.api`). See
[docs/api-contract.md](docs/api-contract.md) for the operations and how to move to a new version.

## Endpoints

The context path is `/unstructured-drafts`; the port is `4550`.

| Method | Path | Purpose |
|---|---|---|
| GET | `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` | Health probes (no user needed) |
| GET | `/actuator/info` | Build and git information |
| GET | `/actuator/prometheus` | Metrics |

The business endpoints are defined by the API contract (eight operations, listed in
[docs/api-contract.md](docs/api-contract.md)). `getSubmission` is implemented; each other operation
answers 501 Not Implemented once authorisation admits the request.

## Security and audit

- **Authentication**: every request outside `/actuator` and `/error` needs the `CJSCPPUID` header,
  which the IDAM gateway sets from the user's session. Without it the service answers 401.
- **Authorisation**: `cp-auth-rules-filter` evaluates the Drools rules in
  `src/main/resources/acl/` against the caller's usersgroups permissions. `ActionHeaderFilter` names
  the action from the request method and path (`ActionRoute.ROUTES`) and refuses vendor media types
  (415/406), so a caller can never choose the action. The CPR operations admit a user with the
  "Send results to admin (CPR)" permission (`object` `results to admin (CPR)`, `action` `Send`) or a
  member of `System Users`; the two send-status reads admit any identified user. Any other request
  is refused with 403. The permission and group names are in `PermissionConstants`.
- **Audit**: `cp-audit-filter-springboot` publishes each request and response to the Common
  Platform audit topic on Artemis. It is off unless `CP_UD_AUDIT_ENABLED=true`. It reads path parameter
  names from the API contract's OpenAPI document (on the classpath through the contract
  dependency); an environment that enables it also needs the `CP_UD_ARTEMIS_*` broker settings.

## Database

PostgreSQL 17 with Flyway. The database and its user are named`unstructured_drafts` (LLD section 9).

Migrations live in `src/main/resources/db/migration`. `V1001__submission_and_submission_email.sql`
creates the two tables of the LLD data model (section 2), `submission` and `submission_email`, in
the `public` schema.

Locally, `docker compose up -d db` starts Postgres on `localhost:55433`:

```bash
psql postgresql://unstructured_drafts:unstructured_drafts@localhost:55433/unstructured_drafts
```

Tests run against a real Postgres 17 through Testcontainers (`PostgresTestConfiguration`), so
Docker must be running.

## Configuration

| Variable | Default | Purpose |
|---|---|---|
| `SERVER_PORT` | `4550` | HTTP port |
| `SERVER_SERVLET_CONTEXT_PATH` | `/unstructured-drafts` | Context path |
| `CP_UD_DATASOURCE_URL` | `jdbc:postgresql://localhost:55433/unstructured_drafts` | Postgres database (local compose default) |
| `CP_UD_DATASOURCE_USERNAME`, `CP_UD_DATASOURCE_PASSWORD` | `unstructured_drafts` | Database user (local compose default; from Key Vault when deployed) |
| `CP_UD_DB_POOL_SIZE`, `CP_UD_DB_MIN_IDLE`, `CP_UD_DB_CONNECTION_TIMEOUT` … | `10`, `2`, `30000` … | Hikari pool settings |
| `CP_UD_BASE_URL` | `http://localhost:8080` | Host of the gateway to the Common Platform context APIs (usersgroups permissions lookup) |
| `AUTHZ_ENABLED` | `true` | Authorisation filter on/off |
| `CP_UD_AUDIT_ENABLED` | `false` | Audit filter on/off |
| `CP_UD_ARTEMIS_HOST_PRIMARY`, `CP_UD_ARTEMIS_PORT` | `localhost`, `61616` | Audit broker |
| `CP_UD_ARTEMIS_USER`, `CP_UD_ARTEMIS_PASSWORD` | empty | Audit broker credentials (from Key Vault) |
| `CP_UD_ARTEMIS_SSL_ENABLED`, `CP_UD_ARTEMIS_VERIFY_HOST` | `false` | Audit broker TLS |
| `CP_UD_ARTEMIS_HA` | `false` | Audit broker high availability |
| `APPLICATIONINSIGHTS_CONNECTION_STRING` | none | Application Insights agent (from Key Vault) |
| `OTEL_TRACES_URL`, `OTEL_METRICS_ENABLED`, `OTEL_METRICS_URL`, `TRACING_SAMPLER_PROBABILITY` | local values | OpenTelemetry export |

## Build and run

Requires JDK 25 and Docker. Always use the Gradle wrapper.

```bash
./gradlew build                     # compile, tests, Checkstyle, PMD and the JaCoCo coverage gate
./gradlew jacocoTestReport check    # what CI runs
./gradlew pmdMain pmdTest           # PMD alone
docker compose up -d                # Postgres, WireMock (stands in for usersgroups) and the service
./scripts/container-smoke.sh        # build the image and check it starts, is ready and is guarded
./gradlew bootRun                   # run from source against `docker compose up -d db wiremock`
```

## CI/CD

GitHub Actions (`.github/workflows/`):

| Workflow | Runs on | What it does |
|---|---|---|
| `ci-draft.yml` → `ci-build-publish.yml` | PRs, pushes to `main` and `team/**`, merge queue | Version, assemble, test + static analysis + coverage gate, container smoke; on push also publish the jar, build and Trivy-scan the image, and trigger ADO pipeline 460 |
| `ci-released.yml` | GitHub release | Reject draft API versions, then the same pipeline with the release version |
| `code-analysis.yml` | PRs | PMD through Gradle |
| `codeql.yml` | PRs, pushes, weekly | CodeQL, SBOM and an OWASP ZAP baseline scan |
| `secrets-scanner.yml` | PRs, pushes, weekly | gitleaks and TruffleHog |
| `post-merge-catch-up.yml` | schedule | Runs main's workflows for merges made by the Actions token (Dependabot) |

ADO pipeline 460 pushes the image to ACR and the shared `springboot-app` Helm chart deploys it.
Secrets come from Azure Key Vault through the Secrets Store CSI driver. See
[docs/PIPELINE.md](docs/PIPELINE.md) and [docs/Logging.md](docs/Logging.md).

## Contributing

See [CONTRIBUTING.md](.github/CONTRIBUTING.md). Code owners: `@hmcts/cp-court-hearing`.

## License

This project is licensed under the [MIT License](LICENSE).
