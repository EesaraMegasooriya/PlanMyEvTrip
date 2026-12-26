#!/bin/sh
# Builds everything and packs only what the server needs into deploy/planmyevtrip-release.tar.gz.
# Raw source files, notes and tools stay on this computer.
set -e
cd "$(dirname "$0")/.."
if [ -z "$JAVA_HOME" ]; then JAVA_HOME=$(/usr/libexec/java_home -v 21); export JAVA_HOME; fi
python3 tools/build_stations.py > /dev/null
mvn -q -f backend/pom.xml package
npm --prefix frontend run build
OUT=$(mktemp -d)
mkdir "$OUT/planmyevtrip" "$OUT/planmyevtrip/data"
cp deploy/Dockerfile deploy/compose.yaml "$OUT/planmyevtrip/"
cp backend/target/planmyevtrip-0.1.0.jar "$OUT/planmyevtrip/app.jar"
cp -R frontend/dist "$OUT/planmyevtrip/web"
cp data/stations.json data/sources.json "$OUT/planmyevtrip/data/"
COPYFILE_DISABLE=1 tar --no-xattrs -czf deploy/planmyevtrip-release.tar.gz -C "$OUT" planmyevtrip
echo "Ready: deploy/planmyevtrip-release.tar.gz"
