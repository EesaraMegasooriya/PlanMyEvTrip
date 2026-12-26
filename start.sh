#!/bin/sh
# Starts PlanMyEvTrip at http://localhost:8080 (press Ctrl+C to stop)
#   ./start.sh           only this computer can open it
#   ./start.sh --phone   phones on the same Wi-Fi can open it too, until you stop it
set -e
cd "$(dirname "$0")"
if lsof -nP -iTCP:8080 -sTCP:LISTEN > /dev/null 2>&1; then
  echo "Port 8080 is already in use. PlanMyEvTrip may be running in another window; stop it first."; exit 1
fi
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
PAGE=frontend/dist/index.html
if [ ! -f "$PAGE" ] || [ -n "$(find frontend/src frontend/public frontend/index.html frontend/package-lock.json frontend/vite.config.ts -type f -newer "$PAGE")" ]; then
  command -v npm > /dev/null || { echo "Node.js is needed to build the page."; exit 1; }
  [ -d frontend/node_modules ] || npm --prefix frontend ci
  npm --prefix frontend run build
fi
if [ "$1" = "--phone" ]; then
  export APP_ADDRESS=0.0.0.0
  IP=$(ipconfig getifaddr en0 || ipconfig getifaddr en1 || true)
  echo "On your phone, on the same Wi-Fi, open: http://${IP:-this-computers-address}:8080"
  echo "Anyone on this Wi-Fi can open it while it runs. Use it only on a network you trust."
fi
export APP_LOGIN=off   # accounts are used on the public server, not on this computer
cd backend && exec "$JAVA_HOME/bin/java" -jar target/planmyevtrip-0.1.0.jar
