#!/usr/bin/env bash
# Runs the build of a script task of the IDE (testIdePerformance or testIdeScenarios) given as the command, with a time
# limit. When the limit passes, it keeps the state of the IDE in the diagnostics directory before it stops the IDE: the
# process list, a thread dump of the IDE, a screenshot of the display, and the logs of the IDE sandbox. It then exits
# with 124, as timeout(1) does, so that the step fails instead of running into the job timeout, which cancels the job
# and skips the upload of the artifacts.
#
# usage: run-performance-smoke.sh <limit in seconds> <diagnostics directory> <command...>
set -u

limit="$1"
diagnostics="$2"
shift 2
script_dir="$(cd "$(dirname "$0")" && pwd)"
# PerformanceTestArgumentProvider of the IntelliJ Platform Gradle Plugin passes this property to the IDE JVM only.
ide_pattern="${IDE_PROCESS_PATTERN:--Dtestscript.filename=}"

# The Java processes whose command line has the pattern, which leaves out this script and its shells.
ide_pids() {
  local pid
  for pid in $(pgrep -f -- "$ide_pattern"); do
    [ "$(basename "$(readlink "/proc/$pid/exe" 2>/dev/null)")" = java ] && echo "$pid"
  done
}

collect_diagnostics() {
  mkdir -p "$diagnostics"
  ps -eo pid,ppid,etime,pcpu,rss,args --forest > "$diagnostics/processes.txt" 2>&1 || true

  for pid in $(ide_pids); do
    # The jcmd next to the java binary of the IDE matches its runtime; the JDK of the job is the fallback.
    jcmd="$(dirname "$(readlink -f "/proc/$pid/exe" 2>/dev/null || echo /nonexistent)")/jcmd"
    [ -x "$jcmd" ] || jcmd="${JAVA_HOME:-/nonexistent}/bin/jcmd"
    if [ -x "$jcmd" ]; then
      timeout 30 "$jcmd" "$pid" Thread.print -l > "$diagnostics/thread-dump-$pid.txt" 2>&1 ||
        echo "::warning::jcmd could not dump the threads of process $pid"
    else
      echo "::warning::No jcmd found for process $pid"
    fi
    # A second dump that does not depend on attaching: the JVM prints it to its output, which is in the step log.
    kill -QUIT "$pid" 2>/dev/null || true
  done

  if [ -n "${DISPLAY:-}" ] && command -v java > /dev/null; then
    timeout 30 java "$script_dir/Screenshot.java" "$diagnostics/screen.png" ||
      echo "::warning::No screenshot of display $DISPLAY"
  else
    echo "::warning::No screenshot: DISPLAY is not set or java is not on the PATH"
  fi

  # The sandbox of the task: config, log, and system directories with the task name as suffix. The
  # copies leave out the .intellijPlatform/sandbox/ prefix: actions/upload-artifact skips paths with a hidden segment.
  find .intellijPlatform/sandbox -mindepth 3 -maxdepth 3 -type d -name 'log*' 2>/dev/null | while read -r log; do
    target="$diagnostics/sandbox/${log#.intellijPlatform/sandbox/}"
    mkdir -p "$(dirname "$target")"
    cp -R "$log" "$target"
  done
}

stop_build() {
  local pids
  pids="$(ide_pids)"
  # shellcheck disable=SC2086 # one PID per word
  [ -n "$pids" ] && kill $pids 2>/dev/null
  for _ in $(seq 1 15); do
    kill -0 "$build" 2>/dev/null || return 0
    sleep 2
  done
  pids="$(ide_pids)"
  # shellcheck disable=SC2086
  [ -n "$pids" ] && kill -KILL $pids 2>/dev/null
  kill "$build" 2>/dev/null
  sleep 5
  kill -KILL "$build" 2>/dev/null || true
}

"$@" &
build=$!
deadline=$((SECONDS + limit))
while kill -0 "$build" 2>/dev/null; do
  if [ "$SECONDS" -ge "$deadline" ]; then
    echo "::error::The IDE run did not finish within $limit s. Collecting diagnostics in $diagnostics"
    collect_diagnostics
    stop_build
    exit 124
  fi
  sleep 5
done
wait "$build"
