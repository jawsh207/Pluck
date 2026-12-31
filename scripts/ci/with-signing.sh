#!/usr/bin/env bash
# Runs a build command with the signing key's password, which only that command (and not the
# build's other steps, or the actions they use) gets to see. build.yml puts the key itself at
# $RUNNER_TEMP/signing.jks first and removes it after the last build; without one, the command runs
# as it is and Gradle signs with a throwaway key.
#
# Usage: SIGNING_PASSWORD=... SIGNING_ALIAS=... with-signing.sh ./gradlew ...
set -euo pipefail
PASS=$(printf '%s' "${SIGNING_PASSWORD:-}" | LC_ALL=C tr -cd '\041-\176')
unset SIGNING_PASSWORD
if [ -f "$RUNNER_TEMP/signing.jks" ]; then
  export ORG_GRADLE_PROJECT_RELEASE_STORE_FILE="$RUNNER_TEMP/signing.jks"
  export ORG_GRADLE_PROJECT_RELEASE_STORE_PASSWORD="$PASS"
  export ORG_GRADLE_PROJECT_RELEASE_KEY_ALIAS="$SIGNING_ALIAS"
  export ORG_GRADLE_PROJECT_RELEASE_KEY_PASSWORD="$PASS"
fi
exec "$@"
