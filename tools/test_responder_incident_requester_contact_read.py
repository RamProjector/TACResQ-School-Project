from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MIGRATION = ROOT / "supabase/migrations/20261202170000_responder_incident_requester_contact_read.sql"
SQL = MIGRATION.read_text(encoding="utf-8").lower()

contact = SQL.split(
    "create or replace function private.tacresq_incident_requester_contact_read(", 1
)[1].split("$function$;", 1)[0]
api = SQL.split(
    "create or replace function public.api_my_incidents()", 1
)[1].split("$function$;", 1)[0]

assert "security definer" in contact and "stable" in contact
assert "actor.auth_user_id = auth.uid()" in contact
assert "actor.account_status = 'active'" in contact
assert "actor.id = i.requester_id" in contact
assert "actor.id = i.assigned_to" in contact
assert "a.incident_id = i.id" in contact and "a.user_id = actor.id" in contact
assert "actor.role = 'dispatcher'" in contact
assert "'name', requester.name" in contact and "'phone', requester.phone" in contact
assert "revoke all" in SQL and "to authenticated" in SQL

assert "security invoker" in api
assert "left join lateral" in api
assert "tacresq_incident_requester_contact_read(i.id)" in api
assert "requester_contact.contact ->> 'name'" in api
assert "requester_contact.contact ->> 'phone'" in api
assert "join public.profiles r on r.id = i.requester_id" not in api
assert "tacresq_is_incident_assignee_read(i.id)" in api

print("PASS: assigned responders can receive incident requester contact fields without broadening profiles RLS.")
