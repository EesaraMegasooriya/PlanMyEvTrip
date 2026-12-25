#!/bin/sh
# Starts PlanMyEVTrip at http://localhost:8080 (press Ctrl+C to stop)
set -e
cd "$(dirname "$0")"
if [ -z "$JAVA_HOME" ] || ! "$JAVA_HOME/bin/java" -version 2>&1 | grep -q '"2[1-9]'; then
  JAVA_HOME=$(/usr/libexec/java_home -v 21) || { echo "Java 21 is needed."; exit 1; }
  export JAVA_HOME
fi
python3 tools/build_stations.py > /dev/null
JAR=backend/target/planmyevtrip-0.1.0.jar
# Build the server the first time, and again whenever its source changed
if [ ! -f "$JAR" ] || [ -n "$(find backend/src backend/pom.xml -type f -newer "$JAR")" ]; then
  mvn -q -f backend/pom.xml package
fi
cd backend && exec "$JAVA_HOME/bin/java" -jar target/planmyevtrip-0.1.0.jar
