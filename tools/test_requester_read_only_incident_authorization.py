from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MIGRATION = ROOT / "supabase/migrations/20261202083437_requester_read_only_incident_authorization.sql"
SQL = MIGRATION.read_text(encoding="utf-8").lower()


def block(start: str, end: str) -> str:
    begin = SQL.index(start)
    finish = SQL.index(end, begin)
    return SQL[begin:finish]


read_helper = block(
    "create or replace function private.tacresq_is_incident_assignee_read(",
    "$function$;",
)
incident_select = block(
    "create policy incidents_read_participant_or_dispatcher",
    "drop policy if exists incident_assignments_read_participants",
)
assignment_select = block(
    "create policy incident_assignments_read_participants",
    "-- rebuild the requester/assigned-unit incident list",
)
my_incidents = block(
    "create or replace function public.api_my_incidents()",
    "$function$;",
)

assert "language sql" in read_helper and "stable" in read_helper
assert "for share" not in read_helper and "for update" not in read_helper
assert "p.account_status = 'active'" in read_helper
assert "a.incident_id = p_incident_id" in read_helper
assert "tacresq_is_incident_assignee_read(id)" in incident_select
assert "tacresq_is_incident_assignee(" not in incident_select
assert "tacresq_is_incident_assignee_read(incident_id)" in assignment_select
assert "tacresq_is_incident_assignee(" not in assignment_select
assert "language sql" in my_incidents and "stable" in my_incidents
assert "tacresq_is_incident_assignee_read(i.id)" in my_incidents
assert "tacresq_is_incident_assignee(" not in my_incidents

print("Requester incident reads use lock-free active-account and assignment authorization.")
