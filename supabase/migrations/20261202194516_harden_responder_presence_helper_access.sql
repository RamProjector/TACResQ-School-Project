BEGIN;
ALTER TABLE private.responder_presence ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE private.responder_presence FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION private.tacresq_responder_is_online(bigint) FROM PUBLIC, anon, authenticated;
COMMIT;
