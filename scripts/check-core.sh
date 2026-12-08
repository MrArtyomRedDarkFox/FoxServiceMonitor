#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac -d "$work" src/main/java/ru/foxmonitor/{Models,ProbeClassifier,StatisticsCalculator}.java src/test/java/ru/foxmonitor/CoreChecks.java
java -cp "$work" ru.foxmonitor.CoreChecks
