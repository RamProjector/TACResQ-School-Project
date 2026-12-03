-- The guarded team-assignment wrapper is the only client entry point.
-- The preserved implementation is an internal SECURITY DEFINER routine.
REVOKE ALL ON FUNCTION private.tacresq_assign_incident_team(bigint,bigint[])
  FROM PUBLIC, anon, authenticated;
