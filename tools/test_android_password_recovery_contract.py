from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
auth_api = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/SupabaseTacApi.kt").read_text(encoding="utf-8")
tac_api = (ROOT / "app/src/main/java/com/tacresq/app/data/remote/TacApi.kt").read_text(encoding="utf-8")
repository = (ROOT / "app/src/main/java/com/tacresq/app/data/repo/TacRepository.kt").read_text(encoding="utf-8")
store = (ROOT / "app/src/main/java/com/tacresq/app/data/local/SessionStore.kt").read_text(encoding="utf-8")
callback = (ROOT / "app/src/main/java/com/tacresq/app/AuthCallbackMessage.kt").read_text(encoding="utf-8")
activity = (ROOT / "app/src/main/java/com/tacresq/app/MainActivity.kt").read_text(encoding="utf-8")
auth_screen = (ROOT / "app/src/main/java/com/tacresq/app/ui/auth/AuthScreen.kt").read_text(encoding="utf-8")
callback_test = (ROOT / "app/src/test/java/com/tacresq/app/AuthCallbackMessageTest.kt").read_text(encoding="utf-8")
api_test = (ROOT / "app/src/test/java/com/tacresq/app/data/remote/SupabasePasswordRecoveryTest.kt").read_text(encoding="utf-8")

checks = {
    "recovery is a separate Supabase Auth capability": "interface TacPasswordRecoveryApi" in tac_api and "TacPasswordRecoveryApi" in auth_api,
    "recovery request uses Supabase recover endpoint and exact app redirect": '@POST("auth/v1/recover")' in auth_api and "AppConfig.AUTH_REDIRECT_URL" in auth_api,
    "callback proof is verified server-side as recovery type": '@POST("auth/v1/verify")' in auth_api and 'val type: String = "recovery"' in auth_api,
    "password update requires recovery bearer token": '@PUT("auth/v1/user")' in auth_api and 'Bearer $accessToken' in auth_api,
    "recovery session stays separate from normal app session": "encryptedRecoverySessionKey" in store and "saveRecoverySession" in repository and "startSession(" not in repository.split("suspend fun verifyPasswordRecovery", 1)[1].split("suspend fun hasPasswordRecoverySession", 1)[0],
    "recovery credentials use Android Keystore encryption": "encrypt(gson.toJson(session))" in store and "encrypted_password_recovery_session_v1" in store,
    "expired recovery sessions are cleared": "expiresAtEpochMillis <= nowEpochMillis" in store and "clearRecoverySession()" in store,
    "callback accepts only exact recovery token-hash query": 'values.keys != setOf("type", "token_hash")' in callback and 'values["type"] != "recovery"' in callback,
    "callback does not accept access tokens from URI": "access_token" not in callback,
    "activity passes recovery proof in memory": "authRecoveryTokenHash" in activity and "onAuthRecoveryTokenHashConsumed" in activity,
    "recognized one-time callback is removed from the launch Intent to prevent replay after Activity recreation": "intent?.data = null" in activity and "already-redeemed link to be replayed" in activity,
    "callback proof is retained until server verification finishes": "state.recoveryStage != PasswordRecoveryStage.VERIFYING" in auth_screen,
    "UI uses neutral anti-enumeration response": "If an account matches that address, a recovery link will be sent." in auth_screen,
    "UI completes verified recovery and confirms the new password": "PasswordRecoveryStage.SET_PASSWORD" in auth_screen and "onUpdatePassword(newPassword, confirmPassword)" in auth_screen,
    "provider failures do not reveal account existence": "We couldn't process that request right now. Try again later." in auth_screen,
    "recovery entry is hidden in the fake demo build": "if (!registering && !BuildConfig.USE_FAKE_API)" in auth_screen,
    "the old disconnected recovery dialog is removed": "Password reset is not connected" not in auth_screen,
    "callback and REST API tests cover proof and update": "recoveryCallbackExtractsOnlyOneTimeTokenHash" in callback_test and "requestVerifyAndUpdatePasswordUseSupabaseRecoveryEndpoints" in api_test,
    "signup confirmation remains typed and resendable": "class EmailConfirmationRequiredException" in tac_api and "resendSignupConfirmation" in auth_api and "auth/v1/resend" in auth_api and "resendSignupConfirmationUsesSupabaseAuthResendEndpoint" in api_test,
    "phone recovery uses Supabase SMS OTP without creating accounts": '@POST("auth/v1/otp")' in auth_api and "createUser = false" in auth_api and 'val type: String = "sms"' in auth_api,
    "phone recovery accepts only an already-confirmed matching Auth phone": "user.authPhone != normalized" in auth_api and "user.phoneConfirmedAt.isNullOrBlank()" in auth_api,
    "phone recovery does not persist first-factor sessions when MFA is enabled": "pendingPasswordRecoveryMfa = PendingPasswordRecoveryMfa" in repository and "saveRecoverySession(recovery)" in repository and "verifyPhonePasswordRecoveryMfa" in repository,
    "phone recovery requires AAL2 and the same Auth user after TOTP": 'jwtAssuranceLevel(elevatedToken) != "aal2"' in auth_api and "elevatedUser.authUserId != originalUser.authUserId" in auth_api,
    "phone recovery has a separate UI method, SMS OTP, and MFA step": 'Text("Mobile number")' in auth_screen and 'Text("Six-digit SMS code")' in auth_screen and "PasswordRecoveryStage.MFA_REQUIRED" in auth_screen,
    "phone recovery has API and ViewModel regression tests": "phoneRecoveryRequestsSmsWithoutCreatingUsersAndChecksConfirmedPhone" in api_test and "phoneRecoveryRequiresVerifiedTotpAndReturnsOnlyAal2Session" in api_test and "phoneRecoveryRequiresAuthenticatorBeforeAllowingPasswordChange" in (ROOT / "app/src/test/java/com/tacresq/app/ui/auth/AuthViewModelMfaTest.kt").read_text(encoding="utf-8"),
}
for name, passed in checks.items():
    print(f"{'PASS' if passed else 'FAIL'}: {name}")
if not all(checks.values()):
    raise SystemExit(1)
