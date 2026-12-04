## Summary
<!-- What changed and why? -->

## Data safety review

- [ ] This change does not reset, truncate, delete, or overwrite production data.
- [ ] No production Supabase credentials or user data are included.
- [ ] Preview/development uses a separate database from production.
- [ ] If persistence, schema, or stored JSON changes: backward compatibility and migration behavior were reviewed.
- [ ] If a production data migration is required: a verified backup and rollback plan exist, and the repository owner approved it.
- [ ] Existing accounts, profiles, projects, connections, messages, and activity remain intact.
- [ ] No automatic seed/reset script will run against production during deployment.

## Testing
- [ ] Relevant tests/build checks pass.
- [ ] Tested on the preview deployment where applicable.

## Reviewer notes
<!-- Mention any database, migration, or persistence risks. -->
