#!/usr/bin/env bash
# Prints the version of the latest stable IntelliJ IDEA release, such as 2026.3.1, for -PplatformVersion and
# -PpluginVerifierIdeVersion. It reads the JetBrains product releases service that the IntelliJ Platform Gradle Plugin
# also reads, so a new release is picked up on the day JetBrains publishes it; EAP and RC builds are not releases there.
set -euo pipefail

url='https://data.services.jetbrains.com/products/releases?code=IIU&type=release&latest=true'
version="$(curl --fail --silent --show-error --retry 3 --retry-all-errors "$url" | jq -r '.IIU[0].version // empty')"
if ! printf '%s' "$version" | grep -Eqx '[0-9]{4}\.[0-9]+(\.[0-9]+)*'; then
  echo "No stable IntelliJ IDEA release version in $url: '$version'" >&2
  exit 1
fi
echo "$version"
