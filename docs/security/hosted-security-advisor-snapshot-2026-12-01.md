# TACResQ hosted Supabase Security Advisor snapshot — 2026-12-01

**Source:** read-only Supabase Security Advisor query against project `kttguamhznoflzagfutr`. Advisor findings were observed at `2026-11-30T23:45:26.836Z`. No setting, migration, role, policy, or application data was changed.

## Findings

| Advisor | Count | Interpretation |
|---|---:|---|
| RLS enabled, no policies | 16 | Expected fail-closed posture for private/telemetry tables. These tables intentionally have no direct client policy; access is through narrowly granted SECURITY DEFINER readers/writers. Verify each table remains without client grants and is not exposed through a new RPC. |
| Authenticated SECURITY DEFINER function executable | 24 | Generic advisor warning for intended authenticated RPC entry points. This is not automatically a vulnerability: the functions are intentionally callable and enforce caller identity, ownership/role checks, and MFA where required. Keep exact grant inventory and runtime authorization tests as release gates. |
| Leaked password protection disabled | 1 | Genuine Auth hardening gap, but the connected organization is on the Free plan. Supabase documents leaked-password protection as available on Pro and above: [Password security](https://supabase.com/docs/guides/auth/password-security). The setting cannot be enabled on the current plan; do not claim it is enabled or try to bypass the plan restriction. |

## Required disposition

1. Keep RLS-enabled/no-policy telemetry tables private and verify no broad grants or unintended RPCs expose them.
2. Continue exact-signature grant checks and runtime tests for all authenticated SECURITY DEFINER endpoints. Do not blanket-revoke them; that would break intended application flows.
3. Keep Admin AAL2/TOTP and server-side ownership checks mandatory. They are compensating controls, not a substitute for leaked-password protection.
4. If TACResQ is moved to Supabase Pro, enable leaked-password protection in Auth settings and rerun the Security Advisor. Until then, verify the available minimum password length and complexity settings through an authorized dashboard review; do not assume their current values from this snapshot.

This is a dated provider snapshot, not a continuous monitoring feed. The live project still has later repository migrations awaiting deployment, so this snapshot must be repeated after any approved migration rollout.
