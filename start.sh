#!/usr/bin/env bash
set -euo pipefail

# Starts Docker's database, optionally loads demo data, then runs the app.
# "./start.sh demo" opens made-up clients and invoices instead. Your own data stays as it is.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

MODE="${1:-}"
if [[ -n "$MODE" && "$MODE" != "demo" ]]; then
  echo "Usage: ./start.sh [demo]" >&2
  exit 1
fi

is_port_8080_busy() {
  if command -v lsof >/dev/null 2>&1; then
    lsof -iTCP:8080 -sTCP:LISTEN >/dev/null 2>&1
  elif command -v ss >/dev/null 2>&1; then
    ss -tlnH "sport = :8080" 2>/dev/null | grep -q ":8080"
  elif command -v nc >/dev/null 2>&1; then
    nc -z 127.0.0.1 8080 >/dev/null 2>&1
  elif command -v python3 >/dev/null 2>&1; then
    python3 -c 'import socket, sys; s = socket.socket(); s.settimeout(0.5); sys.exit(0 if s.connect_ex(("127.0.0.1", 8080)) == 0 else 1)'
  else
    (echo >/dev/tcp/127.0.0.1/8080) >/dev/null 2>&1
  fi
}

if is_port_8080_busy; then
  echo "Something already uses port 8080. Most likely this app still runs in another window." >&2
  echo "Stop the process using port 8080, then run this again." >&2
  exit 1
fi

if ! command -v docker >/dev/null 2>&1 || ! docker info >/dev/null 2>&1; then
  echo "Docker is not running or not installed. Start Docker and try again." >&2
  exit 1
fi

echo "Docker is running. Starting the database..."
if ! docker compose up -d --wait; then
  echo "The database did not start. The message above says why." >&2
  exit 1
fi

if [[ "$MODE" == "demo" ]]; then
  echo "Loading the made-up data..."
  docker compose exec -T postgres psql -q -U invoices -d postgres \
    -c "DROP DATABASE IF EXISTS invoices_demo WITH (FORCE)" \
    -c "CREATE DATABASE invoices_demo"

  if ! docker compose exec -T postgres psql -q -v ON_ERROR_STOP=1 -U invoices -d invoices_demo < samples/demo/demo.sql >/dev/null; then
    echo "The made-up data could not be loaded. The message above says why." >&2
    exit 1
  fi

  rm -rf data/demo-files
  mkdir -p data/demo-files
  if ! cp -R samples/demo/files/. data/demo-files/; then
    echo "The made-up PDFs could not be copied." >&2
    exit 1
  fi

  export DB_URL="jdbc:postgresql://localhost:5433/invoices_demo"
  export STORAGE_DIR="data/demo-files"
fi

echo 'Starting the app. Open http://localhost:8080 when you see "Started InvoiceProcessorApplication".'
exec ./mvnw spring-boot:run