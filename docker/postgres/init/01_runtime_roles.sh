#!/bin/sh
set -eu

: "${CLINIC_BACKEND_DB_PASSWORD:?CLINIC_BACKEND_DB_PASSWORD is required}"
: "${RAG_SERVICE_DB_PASSWORD:?RAG_SERVICE_DB_PASSWORD is required}"

psql --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" --quiet --set=ON_ERROR_STOP=1 <<'SQL'
\getenv backend_password CLINIC_BACKEND_DB_PASSWORD
\getenv rag_password RAG_SERVICE_DB_PASSWORD
\o /dev/null
SELECT format('CREATE ROLE clinic_backend_user LOGIN PASSWORD %L', :'backend_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'clinic_backend_user')
\gexec
SELECT format('ALTER ROLE clinic_backend_user WITH LOGIN PASSWORD %L', :'backend_password')
\gexec
SELECT format('CREATE ROLE rag_service_user LOGIN PASSWORD %L', :'rag_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'rag_service_user')
\gexec
SELECT format('ALTER ROLE rag_service_user WITH LOGIN PASSWORD %L', :'rag_password')
\gexec
SQL