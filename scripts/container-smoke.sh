#!/usr/bin/env bash
#
# Container smoke: build the image, run it against the committed compose dependencies and require it
# to report readiness inside the 60-second budget. Tears the stack down on every exit path, success
# or failure.
#
# This is the local equivalent of the "Container smoke" job in
# .github/workflows/ci-build-publish.yml; both run this same script, so the two cannot drift.
#
#   ./scripts/container-smoke.sh
#   APP_PORT=4560 ./scripts/container-smoke.sh   # when host port 4550 is taken (default 4550)
#
# It proves the packaged artefact starts and answers, which no JUnit suite can: the *IT suites run
# inside the build's JVM and would still pass if the image were unbuildable. After readiness it
# makes two identified requests: one to a path no route names, which the authorisation filter must
# refuse with 403, and one getSubmission by the WireMock user holding the CPR permission, which
# proves the usersgroups lookup and the rule admitted it, the hearing call reached the WireMock
# hearing stub and the database was read: it answers 200 (NOT_STARTED, nothing saved in the
# script's own database).

set -euo pipefail

readonly READINESS_BUDGET_SECONDS=60
readonly DEPENDENCY_BUDGET_SECONDS=120
# The host port docker-compose.yml publishes the application on; both read APP_PORT.
readonly APP_PORT="${APP_PORT:-4550}"
export APP_PORT
readonly BASE_URL="http://localhost:${APP_PORT}/unstructured-drafts"
readonly READINESS_URL="${BASE_URL}/actuator/health/readiness"
readonly BUSINESS_URL="${BASE_URL}/hearings/smoke"
readonly ADMITTED_URL="${BASE_URL}/hearings/7f1c2a4e-0000-4000-8000-000000000001/2026-08-13/submission"
# The WireMock usersgroups user holding "Send results to admin (CPR)" (docker/wiremock).
readonly CPR_USER="11111111-1111-4111-8111-111111111111"

# A project name of this script's own. Everything it creates is namespaced under it, so the
# teardown's `down --volumes` can only ever destroy what this script made, never a developer's own
# `docker compose up` and its database volume.
readonly PROJECT_NAME="unstructureddrafts-smoke"

cd "$(dirname "${BASH_SOURCE[0]}")/.."

compose() {
  docker compose --project-name "$PROJECT_NAME" "$@"
}

log() {
  printf '[container-smoke] %s\n' "$1"
}

teardown() {
  # Captured first: everything below overwrites $?, and the script's real outcome must survive the
  # cleanup rather than be replaced by it.
  local status=$?

  log "tearing down"
  if ! compose logs --no-color --tail 50 app; then
    log "WARNING: could not read the application container's logs"
  fi

  if ! compose down --volumes --remove-orphans; then
    log "FAIL: teardown left containers, networks or volumes behind"
    if [ "$status" -eq 0 ]; then
      status=1
    fi
  fi

  exit "$status"
}
trap teardown EXIT

# Cleared first, then built: the Dockerfile copies build/libs/*.jar whole and the entrypoint takes
# the first non-plain jar, so a jar left from an earlier build under another version could be the
# one smoked.
log "clearing any earlier application jar"
rm -f build/libs/*.jar

log "building the application jar"
./gradlew bootJar

log "starting dependencies"
compose up --detach db wiremock

# Only `db` is waited on: the service cannot start without it (Flyway migrates on start-up).
for dependency in db; do
  log "waiting for ${dependency} to report healthy (budget ${DEPENDENCY_BUDGET_SECONDS}s)"
  deadline=$((SECONDS + DEPENDENCY_BUDGET_SECONDS))
  until [ "$(docker inspect --format '{{.State.Health.Status}}' \
      "$(compose ps --quiet "$dependency")")" = "healthy" ]; do
    if [ "$SECONDS" -ge "$deadline" ]; then
      log "FAIL: ${dependency} did not become healthy within ${DEPENDENCY_BUDGET_SECONDS}s"
      exit 1
    fi
    sleep 2
  done
done

log "building the application image"
compose build app

log "starting the application container"
compose up --detach app

log "polling ${READINESS_URL} (budget ${READINESS_BUDGET_SECONDS}s)"
deadline=$((SECONDS + READINESS_BUDGET_SECONDS))
until curl --silent --fail --max-time 2 "$READINESS_URL" | grep -q '"status":"UP"'; do
  if [ "$SECONDS" -ge "$deadline" ]; then
    log "FAIL: readiness did not report UP within ${READINESS_BUDGET_SECONDS}s"
    exit 1
  fi
  sleep 2
done

log "readiness reported UP within the ${READINESS_BUDGET_SECONDS}s budget; calling ${BUSINESS_URL}"
status_code=$(curl --silent --output /dev/null --write-out '%{http_code}' --max-time 10 \
  -H 'CJSCPPUID: 77777777-7777-4777-8777-777777777777' "$BUSINESS_URL")
if [ "$status_code" != "403" ]; then
  log "FAIL: an identified request to a path no rule admits answered ${status_code}, expected 403"
  exit 1
fi

log "calling ${ADMITTED_URL}"
status_code=$(curl --silent --output /dev/null --write-out '%{http_code}' --max-time 10 \
  -H "CJSCPPUID: ${CPR_USER}" "$ADMITTED_URL")
if [ "$status_code" != "200" ]; then
  log "FAIL: an admitted getSubmission answered ${status_code}, expected 200"
  exit 1
fi

log "PASS: readiness reported UP, an unadmitted request was refused and an admitted getSubmission answered 200"
