#!/bin/sh
set -eu
cd "$(dirname "$0")"
sh build.sh
mkdir -p build/checks
javac --release 17 -encoding UTF-8 -cp build/classes -d build/checks test/flight/*.java
java -cp build/classes:build/checks flight.Checks
