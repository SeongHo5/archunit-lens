#!/usr/bin/env bash
# Runs the command given as arguments up to three times and pauses before each repetition: 60 s, then 120 s
# (RETRY_PAUSE_SECONDS replaces the 60). The workflows use it only for commands that resolve and download
# dependencies, so that a rate limit of an artifact repository does not fail a job; never for a test run.
set -u

attempts=3
pause="${RETRY_PAUSE_SECONDS:-60}"

for attempt in $(seq 1 "$attempts"); do
  "$@" && exit 0
  status=$?
  if [ "$attempt" -lt "$attempts" ]; then
    wait_seconds=$((pause * attempt))
    echo "::warning::Attempt $attempt of $attempts failed with exit code $status; repeating in $wait_seconds s: $*"
    sleep "$wait_seconds"
  fi
done

echo "::error::All $attempts attempts failed; the last one exited with code $status: $*"
exit "$status"
