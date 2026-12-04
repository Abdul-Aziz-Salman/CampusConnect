# CampusConnect Data Safety Policy

This repository's production data is persistent Supabase data, not Git data. Normal code commits and Render deployments must never reset, recreate, truncate, or seed over the production database.

## Production data rules

1. Never run `DROP TABLE`, `TRUNCATE`, broad `DELETE`, destructive table recreation, or database reset against production.
2. Never point preview/development services at the production Supabase project. Each environment must have its own database and server-side credentials.
3. Never commit Supabase keys, passwords, production exports, or user data to Git.
4. Treat `public.campusconnect_state` as the source of truth. Do not delete its row or replace it with an empty/default snapshot during deployment or startup.
5. Preserve existing fields and records when changing the JSON state format. Changes must be backward-compatible or include an explicit, tested migration that preserves all existing records.
6. Before any production schema change, migration, bulk update, data cleanup, or storage-code change:
   - create and verify a recoverable backup/export;
   - test the migration against a separate development database containing representative data;
   - document the rollback/recovery procedure;
   - obtain the repository owner's explicit approval.
7. A failed database read must stop startup. Never silently start with an empty state or fall back to Render's ephemeral filesystem.
8. Code-only deployments must not execute database reset, seed, or migration scripts automatically.
9. Do not reduce message/history retention or remove user activity unless the repository owner explicitly approves that product change.
10. After a production deployment, verify existing accounts, profiles, projects, connections, messages, and activity are still present.

## Important implementation detail

CampusConnect currently persists its application state as one JSON document in the Supabase table `public.campusconnect_state`. The server serializes and upserts the complete document. Therefore, a bug in serialization/loading or two deployments writing to the same database can replace newer state with an incomplete/older snapshot. Keep production and preview databases isolated, and review all changes to `SupabasePersistence`, `ProjectApi`, and the state serialization/loading methods carefully.

## Required workflow

- Work on a development branch.
- Open a pull request to `main`.
- Review the complete diff, especially database, persistence, authentication, and data serialization changes.
- Merge only after the data-safety checklist in `.github/PULL_REQUEST_TEMPLATE.md` is answered.
- Deploy production only from approved `main` changes.
