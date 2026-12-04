-- Run this once in the Supabase SQL Editor.
-- Keep SUPABASE_SERVICE_ROLE_KEY private; set it only as a server environment variable.
create table if not exists public.campusconnect_state (
    id integer primary key check (id = 1),
    data jsonb not null,
    updated_at timestamptz not null default now()
);

alter table public.campusconnect_state enable row level security;
revoke all on table public.campusconnect_state from anon, authenticated;
grant all on table public.campusconnect_state to service_role;
