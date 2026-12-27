#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
sh build.sh
java -cp out Main batch data "${1:-30}" "${2:-35}" results
