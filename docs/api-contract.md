# API contract (CRA-451)

The REST contract for this service is owned by
[hmcts/api-cp-crime-hearing-results-unstructured-drafts](https://github.com/hmcts/api-cp-crime-hearing-results-unstructured-drafts)
(OpenAPI 3.1, `src/main/resources/openapi/openapi-spec.yml`). That repository is the source of truth
for paths, parameters, payloads and error codes; this page records how the service consumes it.
The design behind it is the Low-Level Design ("CRA-CPR Tool Replacement – Low-Level Design"),
sections 3 (API) and 4.9 (access).

## What is imported

| | |
|---|---|
| Artefact | `uk.gov.hmcts.cp:api-cp-crime-hearing-results-unstructured-drafts` |
| Version | `0.0.3` (tag `v0.0.3`), set in `gradle/libs.versions.toml` as `api-unstructureddrafts` |
| Where from | the HMCTS Azure Artifacts feed `hmcts-lib` (already a build repository); also GitHub Packages |
| Gradle | `apiSpec libs.api.unstructureddrafts` in `build.gradle`; `implementation` extends `apiSpec` |
| Interfaces | `uk.gov.hmcts.cp.unstructureddrafts.openapi.api`: `SubmissionApi`, `VersionsApi`, `SendStatusApi` |
| Models | `uk.gov.hmcts.cp.unstructureddrafts.openapi.model` (Lombok builders, `NON_NULL` JSON) |
| OpenAPI document | `openapi/openapi-spec.yml` inside the jar; the audit filter finds it on the classpath |

The interfaces are generated with `interfaceOnly`: each method has a default body answering 501
Not Implemented. Three stub controllers in `uk.gov.hmcts.cp.unstructureddrafts.controllers`
(`SubmissionController`, `VersionsController`, `SendStatusController`) implement them without
overriding any method (CRA-475), so every operation is live, routed and authorised, and answers
501 until its behaviour lands. Implementing an operation means overriding its method in the
matching controller.

Implemented so far: `getSubmission` (CRA-499) and `saveDraft` (CRA-501, CRA-502); the other six
answer 501. Notes on the two (CRA-422, CRA-503):

- **A hearing the hearing service does not know** answers `502` on load (`DEPENDENCY_FAILED`) but
  `422 RULES_FAILED` with `HEARING_DAY_NOT_FOUND` on save (ADR-004): a save checks the hearing as
  one of its business rules, a load has nothing to show without it.
- **Reason for use** is a placeholder (CRA-500, ADR-003): only `REASON_REQUIRED` is checked, any
  other code is accepted, and no wording (`reason_for_use_text`) is stored. The reference data check
  and `REASON_INVALID` come when the reasons requirements are agreed.
- **`rules.canSubmit` can be `true`** for a saved draft although `submitVersion` still answers 501:
  the rule says what the day allows, not which operations are built.
- **Round trip:** what a save answers is what the next load returns (same body and ETag), in the
  order sent, as long as the hearing has not changed; a load leaves out what the hearing no longer
  holds without writing, and the next save removes it from the stored draft (`RoundTripIT`).

## Operations

All paths are under the context path `/unstructured-drafts`. Action names and permissions are the
LLD's (sections 3.2 and 4.9). Each has its route in `ActionRoute.ROUTES` and its rule in
`src/main/resources/acl/unstructured-drafts-rules.drl`. "Send results to admin (CPR)" is the
usersgroups permission `{"object":"results to admin (CPR)","action":"Send"}`, loaded through SDP
(permission ID `ffcda2c7-0924-4e1d-9ea9-4189e53321e8`; `PermissionConstants.accessToUdsPermissions()`). The CPR operations also admit members of
the `System Users` group (`PermissionConstants.SYSTEM_USERS`), for system (service-to-service) callers,
using the CDKS rule pattern (`isMemberOfAnyOfTheSuppliedGroups(..., "System Users")` or the
permission).

"Any identified user" for the send-status reads means any request with a `CJSCPPUID`: those rules
have no condition, so they also admit a user usersgroups does not know, or any user while
usersgroups is unreachable (the authorisation filter then evaluates with an empty identity).

| Operation (interface method) | Method and path | LLD action | Permission |
|---|---|---|---|
| `SubmissionApi.getSubmission` | `GET /hearings/{hearingId}/{hearingDay}/submission` | `unstructured-drafts.get-submission` | "Send results to admin (CPR)" |
| `SubmissionApi.saveDraft` | `PUT /hearings/{hearingId}/{hearingDay}/submission/draft` | `unstructured-drafts.save-draft` | "Send results to admin (CPR)" |
| `SubmissionApi.discardDraftChanges` | `DELETE /hearings/{hearingId}/{hearingDay}/submission/draft` | `unstructured-drafts.discard-draft-changes` | "Send results to admin (CPR)" |
| `VersionsApi.submitVersion` | `POST /hearings/{hearingId}/{hearingDay}/submission/versions` | `unstructured-drafts.submit-version` | "Send results to admin (CPR)" |
| `VersionsApi.getVersions` | `GET /hearings/{hearingId}/{hearingDay}/submission/versions` | `unstructured-drafts.get-versions` | "Send results to admin (CPR)" |
| `VersionsApi.getVersion` | `GET /hearings/{hearingId}/{hearingDay}/submission/versions/{version}` | `unstructured-drafts.get-version` | "Send results to admin (CPR)" |
| `SendStatusApi.getHearingSendStatus` | `GET /hearings/{hearingId}/{hearingDay}/send-status` | `unstructured-drafts.get-hearing-send-status` | any identified user |
| `SendStatusApi.getCourtListSendStatus` | `GET /send-status?courtCentreId=&date=&roomId=` | `unstructured-drafts.get-court-list-send-status` | any identified user |

The LLD writes the version path parameter as `{n}`; the contract names it `{version}`.

### Changes in 0.0.3 (from 0.0.1)

- `discardDraftChanges` moved from `DELETE …/submission/draft/changes` to
  `DELETE …/submission/draft`.
- `getSubmissionById` (`GET /submissions/{submissionId}`) was removed, with its action
  `unstructured-drafts.get-submission-by-id`.
- One hearing per submission (CRA-216): the draft tree has no hearing level. `DraftContent` and
  versions hold `cases` and `applications` directly (both required, at least one entry between
  them, checked by the service), for the hearing in the path only.
- Reason for use (CRA-485): save and submit carry `reasonForUse` (a reference data code); a version
  returns its wording, and the previous reason when it changed. A missing or invalid reason is 422
  (`REASON_REQUIRED`, `REASON_INVALID`), enforced by the service.
- `announcedTime` documented as 24-hour `HH:mm` (`maxLength` 5).

The service needed only the route, rule and test changes for the first two; the model changes
reach the service when the operations are implemented.

Headers in the contract: `CJSCPPUID` (required; the user, set by the IDAM gateway) and the optional
`CPPCLIENTCORRELATIONID` on every operation, and `If-Match` (required, `428` when missing) on
`saveDraft`, `discardDraftChanges` and `submitVersion`. Responses are `application/json`, with
`application/problem+json` for some errors; the contract declares no vendor media type, which
`ActionHeaderFilter` would refuse.

## What checks the import

- `ApiContractTest` pins the operations above against the generated interfaces. A contract version
  that adds, removes or moves an operation fails it, so the change is reviewed together with the
  matching `ActionRoute` and rule. It also checks the OpenAPI document is on the classpath and that
  no operation produces a vendor media type.
- `StubControllersIT` calls every operation through the real filter chain with the WireMock
  usersgroups users in `docker/wiremock`: the CPR permission holder (`1111…`) and a System Users
  member (`2222…`) get 501 (the real outcome for `getSubmission` and `saveDraft`), any other user
  gets 403 on the CPR operations and 501 on send-status. `RoundTripIT` also checks that a 401 or
  403 on either implemented operation calls neither the hearing nor the database.
  `ActionHeaderFilterTest` checks each contract path gets its LLD action.
- `AuditConfigurationIT` starts the application with audit enabled against the real document (the
  audit filter loads its 6 paths); the application would not start without it.
- `./gradlew validateApiSpecVersions` (run by the release workflow) refuses a draft `X.Y.Z-<sha>`
  contract version in a release build.

## Build notes (0.0.1 to 0.0.3)

- The contract's POM lists `org.openapitools:openapi-generator-core` as a runtime dependency. It is
  only needed to generate the contract, so `build.gradle` excludes it.
- The generated interfaces carry Swagger annotations whose library the POM lists as runtime-only.
  `build.gradle` adds `io.swagger.core.v3:swagger-annotations` as `compileOnly` (same version as the
  runtime classpath resolves), otherwise javac warns and `-Werror` fails the build.
- The contract jar also contains a `logback.xml`. The service's own `logback.xml` is first on the
  classpath and wins; Logback logs a warning that the resource occurs twice.

These three are better fixed in the contract repository (generator and parser as build-only
dependencies, Swagger annotations as an API dependency, no `logback.xml` in the jar); remove the
workarounds here once a release does so.

## Moving to a new contract version

1. Make the change in the contract repository, review and release it (`vX.Y.Z`).
2. Set `api-unstructureddrafts` in `gradle/libs.versions.toml` to the new version. A draft
   `X.Y.Z-<sha>` version can be tried on a branch, but must not be merged for a release.
3. Run `./gradlew build`. Update `ApiContractTest`, `ActionRoute.ROUTES` and the rules in
   `src/main/resources/acl/` together for any operation that changed.
