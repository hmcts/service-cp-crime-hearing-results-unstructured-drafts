# service-cp-crime-hearing-results-unstructured-drafts

Unstructured drafts service for the Crime Common Platform (CRA-216, "CPR tool replacement –
Magistrates"). Magistrates' legal advisers type free-text results per offence and application for
one hearing sitting day, save them as a draft, and send them to the courthouse admin inbox as
numbered versions.

> **Status: service foundation only.** The repository has the HMCTS Spring Boot build, security,
> audit, observability and CI/CD baseline. No business endpoint is implemented yet; every business
> request is refused until its endpoint, route and authorisation rule land together.

The REST contract lives in
[api-cp-crime-hearing-results-unstructured-drafts](https://github.com/hmcts/api-cp-crime-hearing-results-unstructured-drafts).
Once it is released, this service consumes it through the `apiSpec` Gradle configuration and
implements the generated interfaces (`uk.gov.hmcts.cp.unstructureddrafts.openapi.api`).

## Endpoints

The context path is `/unstructured-drafts`; the port is `4550`.

| Method | Path | Purpose |
|---|---|---|
| GET | `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` | Health probes (no user needed) |
| GET | `/actuator/info` | Build and git information |
| GET | `/actuator/prometheus` | Metrics |

The business endpoints are defined by the API contract and are not built yet.

## Security and audit

- **Authentication**: every request outside `/actuator` and `/error` needs the `CJSCPPUID` header,
  which the IDAM gateway sets from the user's session. Without it the service answers 401.
- **Authorisation**: `cp-auth-rules-filter` evaluates the Drools rules in
  `src/main/resources/acl/` against the caller's usersgroups permissions. `ActionHeaderFilter` names
  the action from the request method and path (`ActionRoute.ROUTES`) and refuses vendor media types
  (415/406), so a caller can never choose the action. With no routes and no rules yet, every
  business request is refused with 403.
- **Audit**: `cp-audit-filter-springboot` publishes each request and response to the Common
  Platform audit topic on Artemis. It is off unless `AUDIT_ENABLED=true`, and it can only be
  enabled once the API contract artefact (which carries the OpenAPI document the filter reads) is a
  dependency.

## Configuration

| Variable | Default | Purpose |
|---|---|---|
| `SERVER_PORT` | `4550` | HTTP port |
| `SERVER_SERVLET_CONTEXT_PATH` | `/unstructured-drafts` | Context path |
| `CP_BASE_URL` | `http://localhost:8080` | Host of the gateway to the Common Platform context APIs (usersgroups permissions lookup) |
| `AUTHZ_ENABLED` | `true` | Authorisation filter on/off |
| `AUDIT_ENABLED` | `false` | Audit filter on/off |
| `AUDIT_ARTEMIS_HOSTS`, `AUDIT_ARTEMIS_PORT` | `localhost`, `61616` | Audit broker |
| `AUDIT_ARTEMIS_USER`, `AUDIT_ARTEMIS_PASSWORD` | empty | Audit broker credentials (from Key Vault) |
| `AUDIT_ARTEMIS_SSL_ENABLED`, `AUDIT_ARTEMIS_VERIFY_HOST` | `false` | Audit broker TLS |
| `APPLICATIONINSIGHTS_CONNECTION_STRING` | none | Application Insights agent (from Key Vault) |
| `OTEL_TRACES_URL`, `OTEL_METRICS_ENABLED`, `OTEL_METRICS_URL`, `TRACING_SAMPLER_PROBABILITY` | local values | OpenTelemetry export |

## Build and run

Requires JDK 25 and Docker. Always use the Gradle wrapper.

```bash
./gradlew build                     # compile, tests, Checkstyle, PMD and the JaCoCo coverage gate
./gradlew jacocoTestReport check    # what CI runs
./gradlew pmdMain pmdTest           # PMD alone
docker compose up -d                # WireMock (stands in for usersgroups) and the service
./scripts/container-smoke.sh        # build the image and check it starts, is ready and is guarded
./gradlew bootRun                   # run from source against `docker compose up -d wiremock`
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
