import { lazy, Suspense, useCallback, useEffect, useState } from "react";
import type { FormEvent } from "react";
import type { Session } from "@supabase/supabase-js";
import { AlertCircle, ArrowLeft, ArrowUpRight, CheckCircle2, Eye, EyeOff, LoaderCircle, LogOut, Mail, ShieldAlert } from "lucide-react";
import { Brand } from "@/components/Brand";
import AdminMfaGate from "@/components/AdminMfaGate";
import { getMyProfile, getSupabase } from "@/lib/supabase";
import type { TacruProfile } from "@/lib/supabase";

const AdminConsole = lazy(() => import("@/pages/AdminConsole"));

const ADMIN_PORTAL_RECOVERY_REDIRECT_URL = "https://tacresq-school-project.onrender.com/admin/";

interface HomeProps {
  session: Session | null;
  passwordRecovery: boolean;
  recoveryLinkInvalid: boolean;
}

function authErrorStatus(cause: unknown): number | null {
  if (typeof cause !== "object" || cause === null || !("status" in cause)) return null;
  const status = (cause as { status?: unknown }).status;
  return typeof status === "number" ? status : null;
}

function isAuthRateLimitError(cause: unknown): boolean {
  if (authErrorStatus(cause) === 429) return true;
  if (typeof cause !== "object" || cause === null) return false;
  if ("code" in cause) {
    const code = (cause as { code?: unknown }).code;
    if (code === "over_request_rate_limit" || code === "over_email_send_rate_limit") return true;
  }
  if (!("message" in cause)) return false;
  const message = (cause as { message?: unknown }).message;
  return typeof message === "string" && /rate limit|too many requests/i.test(message);
}

function parseRetryAfterSeconds(value: string | null): number | null {
  const normalized = value?.trim() ?? "";
  if (!/^\d+$/.test(normalized)) return null;
  const seconds = Number(normalized);
  return Number.isSafeInteger(seconds) && seconds > 0 ? Math.min(seconds, 900) : null;
}

function AdminWorkspaceLoading() {
  return (
    <main className="loading-screen" aria-live="polite">
      <Brand />
      <LoaderCircle size={22} className="spin" aria-hidden="true" />
      <span>Loading the secure Admin workspace…</span>
    </main>
  );
}

function LoginScreen({ recoveryLinkInvalid = false }: { recoveryLinkInvalid?: boolean }) {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [mode, setMode] = useState<"signin" | "forgot">("signin");
  const [notice, setNotice] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [retryAfterSeconds, setRetryAfterSeconds] = useState<number | null>(null);
  const retryActive = retryAfterSeconds !== null;

  useEffect(() => {
    if (!retryActive) return;
    const interval = window.setInterval(() => {
      setRetryAfterSeconds((current) => current === null || current <= 1 ? null : current - 1);
    }, 1000);
    return () => window.clearInterval(interval);
  }, [retryActive]);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (retryAfterSeconds !== null) return;
    setSubmitting(true);
    setError(null);
    setNotice(null);
    try {
      // Password sign-in must pass through Render's trusted source-IP and
      // account-plus-source failure limits. Never fall back to direct Auth.
      const response = await fetch("/api/supabase/auth/login", {
        method: "POST",
        headers: { Accept: "application/json", "Content-Type": "application/json" },
        cache: "no-store",
        body: JSON.stringify({ email: email.trim(), password }),
      });
      if (response.status === 429) {
        const retryAfter = parseRetryAfterSeconds(response.headers.get("Retry-After"));
        if (retryAfter !== null) setRetryAfterSeconds(retryAfter);
        else setError("Too many sign-in requests were received. Wait before trying again.");
        return;
      }
      if ([400, 401, 403, 422].includes(response.status)) {
        setError("The email or password is incorrect. Check your details and try again.");
        return;
      }
      if (!response.ok) {
        setError("The sign-in service is temporarily unavailable. Please try again.");
        return;
      }

      const session = await response.json() as { access_token?: unknown; refresh_token?: unknown };
      if (typeof session.access_token !== "string" || !session.access_token.trim()
        || typeof session.refresh_token !== "string" || !session.refresh_token.trim()) {
        setError("The sign-in service returned an invalid response. Please try again.");
        return;
      }
      const { error: sessionError } = await getSupabase().auth.setSession({
        access_token: session.access_token,
        refresh_token: session.refresh_token,
      });
      if (sessionError) {
        setError("Sign-in could not be completed. Check your connection and try again.");
        return;
      }
      setPassword("");
      setShowPassword(false);
    } catch {
      setError("Sign-in could not be completed. Check your connection and try again.");
    } finally {
      setSubmitting(false);
    }
  }

  async function handleForgotPassword(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setSubmitting(true);
    setError(null);
    setNotice(null);
    try {
      const redirectTo = ADMIN_PORTAL_RECOVERY_REDIRECT_URL;
      const { error: resetError } = await getSupabase().auth.resetPasswordForEmail(email.trim(), { redirectTo });
      if (resetError) {
        setError(isAuthRateLimitError(resetError)
          ? "Too many recovery requests were received. Wait before requesting another email."
          : "We couldn't send the recovery request right now. Please try again later.");
        return;
      }
      setNotice("If an account matches that email address, a password-reset link will be sent. Check your inbox and spam folder.");
    } catch {
      setError("We couldn't send the recovery request right now. Please try again later.");
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <main className="login-page">
      <section className="login-story">
        <Brand inverse />
        <div className="login-story__body">
          <p className="eyebrow eyebrow--light"><span className="login-story__signal-dot" /> TACRESQ · ADMIN PORTAL</p>
          <h1>A clear view of the accounts and activity behind TACResQ.</h1>
          <div className="login-story__visual" aria-hidden="true">
            <svg viewBox="0 0 620 270" role="presentation">
              <defs>
                <linearGradient id="portal-route" x1="0" y1="0" x2="1" y2="1">
                  <stop offset="0" stopColor="#91B7A2" />
                  <stop offset="1" stopColor="#F36A43" />
                </linearGradient>
                <linearGradient id="portal-panel" x1="0" y1="0" x2="1" y2="1">
                  <stop offset="0" stopColor="#28434A" />
                  <stop offset="1" stopColor="#1B333B" />
                </linearGradient>
              </defs>
              <rect x="1" y="1" width="618" height="268" rx="16" fill="url(#portal-panel)" stroke="#52716C" strokeOpacity=".5" />
              <g stroke="#A7C0B2" strokeOpacity=".12" strokeWidth="1">
                {Array.from({ length: 13 }, (_, i) => <path key={"v"+i} d={"M"+(28+i*47)+" 18 V252"} />)}
                {Array.from({ length: 5 }, (_, i) => <path key={"h"+i} d={"M18 "+(34+i*48)+" H602"} />)}
              </g>
              <path d="M40 208 C112 208 110 90 192 90 S285 186 354 155 S444 47 570 62" fill="none" stroke="url(#portal-route)" strokeWidth="3" strokeLinecap="round" strokeDasharray="5 8" />
              <path d="M40 208 C112 208 110 90 192 90 S285 186 354 155 S444 47 570 62" fill="none" stroke="#91B7A2" strokeOpacity=".16" strokeWidth="17" strokeLinecap="round" />
              <g fill="#142A31" stroke="#A9C8B4" strokeWidth="2">
                <circle cx="40" cy="208" r="7" /><circle cx="192" cy="90" r="7" /><circle cx="354" cy="155" r="7" /><circle cx="570" cy="62" r="7" />
              </g>
              <g fill="#F3F4ED" fontFamily="IBM Plex Mono, monospace" fontSize="9" letterSpacing="1.2">
                <text x="30" y="235">ACCOUNTS</text><text x="165" y="66">PERMISSIONS</text><text x="326" y="184">ACTIVITY</text><text x="531" y="39">HISTORY</text>
              </g>
              <g transform="translate(376 188)">
                <rect width="214" height="55" rx="9" fill="#F0F1EB" fillOpacity=".96" />
                <circle cx="20" cy="20" r="5" fill="#28735D" />
                <text x="34" y="23" fill="#1C3035" fontFamily="IBM Plex Mono, monospace" fontSize="8" letterSpacing="1">ADMIN ACCESS</text>
                <text x="16" y="42" fill="#52666A" fontFamily="DM Sans, sans-serif" fontSize="11">For approved administrators only</text>
              </g>
            </svg>
            <div className="login-story__visual-caption"><span>ADMIN TOOLS</span><strong>Accounts <i>·</i> Permissions <i>·</i> Activity</strong></div>
          </div>
        </div>
        <div className="login-story__footer"><span>ADMINISTRATOR ACCESS</span><span>APPROVED ADMINISTRATORS ONLY</span></div>
      </section>
      <section className="login-form-wrap">
        <div className="login-form-card">
          <div className="login-mobile-brand"><Brand /></div>
          <p className="eyebrow">ADMIN PORTAL ACCESS</p>
          <h2>{mode === "forgot" ? "Reset your password" : "Administrator sign in"}</h2>
          <p className="muted">{mode === "forgot" ? "Enter the email address associated with your TACResQ account. We'll send a recovery link if an account matches." : "Sign in with the email and password for your TACResQ administrator account."}</p>
          <form className="login-form" onSubmit={mode === "forgot" ? handleForgotPassword : handleSubmit} aria-busy={submitting}>
            <label htmlFor="email">Email address</label>
            <input id="email" name="email" type="email" autoComplete="username" placeholder="admin@example.org" value={email} onChange={(event) => setEmail(event.target.value)} required />
            {mode === "signin" && <>
              <label htmlFor="password">Password</label>
              <div className="auth-password-control">
                <input id="password" name="password" type={showPassword ? "text" : "password"} autoComplete="current-password" placeholder="Enter your password" value={password} onChange={(event) => setPassword(event.target.value)} required />
                <button className="auth-password-toggle" type="button" onClick={() => setShowPassword((visible) => !visible)} aria-label={showPassword ? "Hide password" : "Show password"} aria-controls="password">{showPassword ? <EyeOff size={17} /> : <Eye size={17} />}</button>
              </div>
              <div className="login-form__aux"><button className="login-recovery-link" type="button" onClick={() => { setMode("forgot"); setPassword(""); setShowPassword(false); setError(null); setNotice(null); setRetryAfterSeconds(null); }}>Forgot password?</button></div>
            </>}
            {recoveryLinkInvalid && <div className="inline-alert inline-alert--error" role="alert"><AlertCircle size={17} />This password-reset link is invalid or expired. Request a new recovery link to continue.</div>}
            {error && <div className="inline-alert inline-alert--error" role="alert"><AlertCircle size={17} />{error}</div>}
            {mode === "signin" && retryAfterSeconds !== null && (
              <div className="inline-alert inline-alert--error" role="alert"><AlertCircle size={17} />Too many sign-in requests. Try again in {retryAfterSeconds} seconds.</div>
            )}
            {notice && <div className="inline-alert inline-alert--success" role="status"><CheckCircle2 size={17} />{notice}</div>}
            <button className="button button--primary button--wide" type="submit" disabled={submitting || (mode === "signin" && retryAfterSeconds !== null)}>
              {submitting ? <><LoaderCircle size={17} className="spin" /> {mode === "forgot" ? "Sending recovery link…" : "Verifying access…"}</> : mode === "forgot" ? <>Send recovery link <Mail size={17} /></> : retryAfterSeconds !== null ? <>Try again in {retryAfterSeconds}s</> : <>Open admin portal <ArrowUpRight size={17} /></>}
            </button>
            {mode === "forgot" && <button className="login-form__back" type="button" onClick={() => { setMode("signin"); setError(null); setNotice(null); setRetryAfterSeconds(null); }}><ArrowLeft size={15} /> Back to sign in</button>}
          </form>
        </div>
      </section>
    </main>
  );
}

function PasswordRecoveryScreen({ onReturnToSignIn }: { onReturnToSignIn: () => void }) {
  const [password, setPassword] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [showConfirmation, setShowConfirmation] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [completed, setCompleted] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function handleUpdate(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(null);
    if (password.length < 12 || password.length > 72) {
      setError("Use a password between 12 and 72 characters.");
      return;
    }
    if (password !== confirmation) {
      setError("The passwords do not match.");
      return;
    }
    setSubmitting(true);
    try {
      const { error: updateError } = await getSupabase().auth.updateUser({ password });
      if (updateError) throw updateError;
      setPassword("");
      setConfirmation("");
      setShowPassword(false);
      setShowConfirmation(false);
      setCompleted(true);
      const recoveryUrl = new URL(window.location.href);
      ["auth", "code", "error", "error_code", "error_description", "type"].forEach((key) => recoveryUrl.searchParams.delete(key));
      window.history.replaceState(window.history.state, "", `${recoveryUrl.pathname}${recoveryUrl.search}`);
    } catch (cause) {
      setError("The password could not be updated. The recovery link may have expired or is no longer valid. Request a new link and try again.");
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <main className="login-page login-page--recovery">
      <section className="login-form-wrap">
        <div className="login-form-card">
          <div className="login-mobile-brand"><Brand /></div>
          <p className="eyebrow">ACCOUNT RECOVERY</p>
          <h2>{completed ? "Password updated" : "Choose a new password"}</h2>
          <p className="muted">{completed ? "Your TACResQ password has been updated. Return to sign in with the new password." : "Use a new password for your TACResQ account. Your recovery link must still be valid."}</p>
          {!completed ? (
            <form className="login-form" onSubmit={handleUpdate} aria-busy={submitting}>
              <label htmlFor="new-password">New password</label>
              <div className="auth-password-control">
                <input id="new-password" type={showPassword ? "text" : "password"} autoComplete="new-password" minLength={12} maxLength={72} value={password} onChange={(event) => setPassword(event.target.value)} required />
                <button className="auth-password-toggle" type="button" onClick={() => setShowPassword((visible) => !visible)} aria-label={showPassword ? "Hide new password" : "Show new password"} aria-controls="new-password">{showPassword ? <EyeOff size={17} /> : <Eye size={17} />}</button>
              </div>
              <label htmlFor="confirm-password">Confirm new password</label>
              <div className="auth-password-control">
                <input id="confirm-password" type={showConfirmation ? "text" : "password"} autoComplete="new-password" minLength={12} maxLength={72} value={confirmation} onChange={(event) => setConfirmation(event.target.value)} required />
                <button className="auth-password-toggle" type="button" onClick={() => setShowConfirmation((visible) => !visible)} aria-label={showConfirmation ? "Hide confirmation password" : "Show confirmation password"} aria-controls="confirm-password">{showConfirmation ? <EyeOff size={17} /> : <Eye size={17} />}</button>
              </div>
              <p className="login-password-hint">12–72 characters. Choose a password you do not use elsewhere.</p>
              {error && <div className="inline-alert inline-alert--error" role="alert"><AlertCircle size={17} />{error}</div>}
              <button className="button button--primary button--wide" type="submit" disabled={submitting}>{submitting ? <><LoaderCircle size={17} className="spin" /> Updating password…</> : "Update password"}</button>
            </form>
          ) : (
            <button className="button button--primary button--wide" type="button" onClick={onReturnToSignIn}>Return to sign in</button>
          )}
        </div>
      </section>
    </main>
  );
}

function AccessScreen({ title, description, onSignOut, icon = "shield" }: {
  title: string;
  description: string;
  onSignOut: () => void;
  icon?: "shield" | "error";
}) {
  return (
    <main className="gate-screen">
      <header className="gate-header"><Brand /><button className="button button--quiet" onClick={onSignOut}><LogOut size={16} /> Sign out</button></header>
      <section className="gate-card">
        <div className={`gate-icon${icon === "error" ? " gate-icon--error" : ""}`}>{icon === "error" ? <AlertCircle size={24} /> : <ShieldAlert size={24} />}</div>
        <p className="eyebrow">ACCOUNT ACCESS</p>
        <h1>{title}</h1>
        <p className="muted">{description}</p>
      </section>
    </main>
  );
}

export default function Home({ session, passwordRecovery, recoveryLinkInvalid }: HomeProps) {
  const [profile, setProfile] = useState<TacruProfile | null>(null);
  const [profileLoading, setProfileLoading] = useState(Boolean(session));
  const [profileError, setProfileError] = useState<string | null>(null);

  useEffect(() => {
    if (!session || passwordRecovery) {
      setProfile(null);
      setProfileLoading(false);
      setProfileError(null);
      return;
    }
    let current = true;
    setProfile(null);
    setProfileError(null);
    setProfileLoading(true);
    void getMyProfile().then((result) => {
      if (current) setProfile(result);
    }).catch((cause: unknown) => {
      if (current) setProfileError(cause instanceof Error ? cause.message : "Could not verify this account's TACResQ role.");
    }).finally(() => {
      if (current) setProfileLoading(false);
    });
    return () => { current = false; };
  }, [session?.user.id, session?.access_token, passwordRecovery]);

  const handleSignOut = useCallback(() => {
    void getSupabase().auth.signOut({ scope: "local" });
  }, []);

  if (passwordRecovery && session) return <PasswordRecoveryScreen onReturnToSignIn={() => { void getSupabase().auth.signOut({ scope: "local" }); }} />;
  if (!session) return <LoginScreen recoveryLinkInvalid={recoveryLinkInvalid} />;
  if (profileLoading) return <main className="loading-screen"><Brand /><LoaderCircle size={22} className="spin" /><span>Checking administrator access…</span></main>;
  if (profileError) return <AccessScreen title="We couldn't verify this profile." description={profileError} onSignOut={handleSignOut} icon="error" />;
  if (!profile) return <AccessScreen title="A TACResQ profile is required." description="This account is signed in, but no linked TACResQ profile was returned. Ask a trusted project administrator to verify the account mapping." onSignOut={handleSignOut} />;
  if (profile.role === "admin") return <AdminMfaGate key={session.access_token} onSignOut={handleSignOut}><Suspense fallback={<AdminWorkspaceLoading />}><AdminConsole profile={profile} onSignOut={handleSignOut} /></Suspense></AdminMfaGate>;
  if (profile.role === "dispatcher") {
    return <AccessScreen title="Dispatch is handled in the Android app." description="The web dispatch dashboard has been retired to keep dispatch operations in one place. Sign in to the TACResQ Android app to manage incident queues, assignments, and response progress." onSignOut={handleSignOut} />;
  }
  return <AccessScreen title="Administrator access is required." description="This account is signed in, but its TACResQ profile is not authorized to use the administrator portal." onSignOut={handleSignOut} />;
}
