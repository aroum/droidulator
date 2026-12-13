#!/usr/bin/env bash
set -euo pipefail

PERFORMANCE_ITERATIONS="${PERFORMANCE_ITERATIONS:-3}"
if [[ ! "$PERFORMANCE_ITERATIONS" =~ ^([1-9]|10)$ ]]; then
  echo 'PERFORMANCE_ITERATIONS must be an integer from 1 to 10' >&2
  exit 1
fi

if [[ "${COMPARE_R8:-false}" == true ]]; then
  for mode in baseline r8; do
    optimize=false
    if [[ "$mode" == r8 ]]; then optimize=true; fi
    report_dir="performance-artifacts/$mode"
    COMPARE_R8=false PERFORMANCE_R8="$optimize" PERFORMANCE_ARTIFACT_DIR="$report_dir" bash "$0"
    mv macrobenchmark/build/outputs/connected_android_test_additional_output "$report_dir/benchmark-output"
    mv macrobenchmark/build/outputs/androidTest-results "$report_dir/androidTest-results"
  done
  exit 0
fi

artifacts="${PERFORMANCE_ARTIFACT_DIR:-performance-artifacts}"
r8="${PERFORMANCE_R8:-false}"
mkdir -p "$artifacts"
collect() {
  local result=$?
  trap - EXIT
  adb logcat -d > "$artifacts/logcat.txt" 2>&1 || true
  adb shell dumpsys meminfo com.cardputer.cardulator.benchmark > "$artifacts/memory.txt" 2>&1 || true
  adb shell dumpsys gfxinfo com.cardputer.cardulator.benchmark > "$artifacts/frames.txt" 2>&1 || true
  if [[ "$result" != 0 ]]; then
    adb exec-out screencap -p > "$artifacts/failure.png" 2>/dev/null || true
    adb shell uiautomator dump /sdcard/performance-window.xml >/dev/null 2>&1 || true
    adb pull /sdcard/performance-window.xml "$artifacts/window.xml" >/dev/null 2>&1 || true
  fi
  exit "$result"
}
trap collect EXIT

if [[ "$r8" == false && "${PERFORMANCE_STARTUP_ONLY:-false}" != true ]]; then
# Check incremental/full color equivalence on the same isolated benchmark package
# before measuring it. The class filter belongs only to this invocation.
./gradlew :app:testBenchmarkUnitTest :app:connectedBenchmarkAndroidTest \
  -PperformanceBenchmarks=true -PtestAbi=x86_64 -PbenchmarkR8="$r8" \
  -Pandroid.testInstrumentationRunnerArguments.ephemeralDevice=true \
  '-Pandroid.testInstrumentationRunnerArguments.class=com.cardputer.cardulator.AndroidRegressionTest#highlightingIsImmediateAndCommentsMaskTokensInBothEditors' \
  --max-workers=2 --stacktrace 2>&1 | tee "$artifacts/highlighting-regression.log"

python3 - <<'PY'
from pathlib import Path
import xml.etree.ElementTree as ET
cases = [case for report in Path('app/build/outputs/androidTest-results/connected/benchmark').rglob('TEST-*.xml')
         for case in ET.parse(report).getroot().iter('testcase')
         if case.get('name') == 'highlightingIsImmediateAndCommentsMaskTokensInBothEditors']
assert len(cases) == 1, f'Expected one highlighting regression result, found {len(cases)}'
assert not any(cases[0].find(tag) is not None for tag in ('failure', 'error', 'skipped'))
PY
fi

scenario_args=()
if [[ "${PERFORMANCE_STARTUP_ONLY:-false}" == true ]]; then
  scenario_args+=('-Pandroid.testInstrumentationRunnerArguments.class=com.cardputer.cardulator.benchmarks.PerformanceBenchmark#coldStartup')
fi

# Suppress only the expected emulator warning. Debuggable/not-profileable errors remain fatal.
./gradlew :macrobenchmark:connectedBenchmarkAndroidTest \
  -PperformanceBenchmarks=true -PtestAbi=x86_64 -PbenchmarkR8="$r8" \
  -Pandroid.testInstrumentationRunnerArguments.ephemeralDevice=true \
  -Pandroid.testInstrumentationRunnerArguments.performanceIterations="$PERFORMANCE_ITERATIONS" \
  -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR \
  "${scenario_args[@]}" --max-workers=2 --stacktrace 2>&1 | tee "$artifacts/gradle.log"
