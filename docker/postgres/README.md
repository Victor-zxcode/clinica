# PostgreSQL runtime roles

Configure these values in the deployment secret store or local `.env` before starting Compose; do not commit their values:

- `DATABASE_MIGRATION_USERNAME` and `DATABASE_MIGRATION_PASSWORD`: privileged Flyway/bootstrap identity. The local Compose default username is `clinic_migration`.
- `CLINIC_BACKEND_DB_PASSWORD`: password for Spring's `clinic_backend_user`.
- `RAG_SERVICE_DB_PASSWORD`: password for Quarkus's `rag_service_user`.

The image bootstrap script provisions the two runtime logins on a new PostgreSQL data volume. Flyway V15 grants Spring access to relational tables and limits Quarkus to CRUD on `tb_prontuario_embeddings`; V16 adds the backend-only FTS index. Existing volumes must be provisioned with the role bootstrap script using the privileged database identity before deploying the application version that requires the new runtime credentials.