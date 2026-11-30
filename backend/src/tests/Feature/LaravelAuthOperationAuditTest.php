<?php

namespace Tests\Feature;

use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\Http;
use Illuminate\Support\Facades\RateLimiter;
use Illuminate\Support\Str;
use Tests\TestCase;

class LaravelAuthOperationAuditTest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();
        config([
            'tacru.supabase_url' => 'https://tacresq-audit.example.test',
            'tacru.supabase_secret_key' => 'synthetic-server-secret',
        ]);
        Http::fake(['*' => Http::response(null, 201)]);
    }

    private function user(string $email = 'audit-user@example.test'): User
    {
        return User::create([
            'name' => 'Audit Test User',
            'email' => $email,
            'password' => 'synthetic-current-password',
            'role' => 'requester',
        ]);
    }

    private function assertAuthEvent(string $operation, string $outcome, int $status, ?int $actorLocalUserId = null): void
    {
        Http::assertSent(function ($request) use ($operation, $outcome, $status, $actorLocalUserId): bool {
            $payload = $request->data();
            return $request->method() === 'POST'
                && $request->url() === 'https://tacresq-audit.example.test/rest/v1/api_operation_logs'
                && $request->hasHeader('Authorization', 'Bearer synthetic-server-secret')
                && ($payload['provider'] ?? null) === 'laravel_auth'
                && ($payload['operation'] ?? null) === $operation
                && ($payload['source'] ?? null) === 'render_api'
                && ($payload['outcome'] ?? null) === $outcome
                && ($payload['http_status'] ?? null) === $status
                && Str::isUuid($payload['correlation_id'] ?? '')
                && ($payload['actor_auth_user_id'] ?? null) === null
                && ($payload['auth_session_id'] ?? null) === null
                && ($payload['actor_local_user_id'] ?? null) === $actorLocalUserId
                && !array_key_exists('email', $payload)
                && !array_key_exists('password', $payload)
                && !array_key_exists('access_token', $payload)
                && !array_key_exists('request_body', $payload)
                && !array_key_exists('user_id', $payload);
        });
    }

    public function test_login_success_and_credential_rejection_emit_metadata_only_events(): void
    {
        $user = $this->user();
        $this->postJson('/api/login', [
            'email' => $user->email,
            'password' => 'synthetic-current-password',
        ])->assertOk();
        $this->assertAuthEvent('auth.login', 'success', 200, (int) $user->getKey());

        $this->postJson('/api/login', [
            'email' => 'unknown@example.test',
            'password' => 'synthetic-wrong-password',
        ])->assertUnprocessable();
        $this->assertAuthEvent('auth.login', 'rejected', 422);
        Http::assertSentCount(2);
    }

    public function test_registration_success_and_duplicate_rejection_emit_events_without_identity_data(): void
    {
        $this->postJson('/api/register', [
            'name' => 'New Audit User',
            'email' => 'new-audit-user@example.test',
            'password' => 'synthetic-register-password',
        ])->assertCreated();
        $registeredUser = User::where('email', 'new-audit-user@example.test')->firstOrFail();
        $this->assertAuthEvent('auth.register', 'success', 201, (int) $registeredUser->getKey());

        $this->postJson('/api/register', [
            'name' => 'Existing Audit User',
            'email' => 'new-audit-user@example.test',
            'password' => 'synthetic-register-password',
        ])->assertUnprocessable();
        $this->assertAuthEvent('auth.register', 'rejected', 422);
        Http::assertSentCount(2);
    }

    public function test_logout_and_logout_all_emit_separate_success_events(): void
    {
        $user = $this->user();
        $token = $user->createToken('audit-logout')->plainTextToken;
        $this->withToken($token)->postJson('/api/logout')->assertNoContent();
        $this->assertAuthEvent('auth.logout', 'success', 204, (int) $user->getKey());

        // Feature tests reuse the application container across simulated HTTP
        // requests. Clear Sanctum's cached guard so the next request resolves
        // the newly supplied bearer token exactly as a separate production
        // request would.
        $this->app['auth']->forgetGuards();
        $user = $this->user('audit-logout-all@example.test');
        $token = $user->createToken('audit-logout-all')->plainTextToken;
        $this->withToken($token)->postJson('/api/logout-all')->assertOk();
        $this->assertAuthEvent('auth.logout_all', 'success', 200, (int) $user->getKey());
        Http::assertSentCount(2);
    }

    public function test_password_change_success_and_rejected_current_password_emit_events(): void
    {
        $user = $this->user();
        $token = $user->createToken('audit-password-change')->plainTextToken;
        $this->withToken($token)->postJson('/api/change-password', [
            'current_password' => 'synthetic-current-password',
            'password' => 'synthetic-new-password-2026',
            'password_confirmation' => 'synthetic-new-password-2026',
        ])->assertOk();
        $this->assertAuthEvent('auth.change_password', 'success', 200, (int) $user->getKey());

        // Password rotation revokes the token and guard state; the next test
        // request must authenticate independently with its own bearer token.
        $this->app['auth']->forgetGuards();
        $user = $this->user('audit-password-reject@example.test');
        $token = $user->createToken('audit-password-reject')->plainTextToken;
        $this->withToken($token)->postJson('/api/change-password', [
            'current_password' => 'synthetic-wrong-password',
            'password' => 'synthetic-new-password-2026',
            'password_confirmation' => 'synthetic-new-password-2026',
        ])->assertUnprocessable();
        $this->assertAuthEvent('auth.change_password', 'rejected', 422, (int) $user->getKey());
        Http::assertSentCount(2);
    }

    public function test_malformed_authentication_requests_emit_metadata_only_rejection_events(): void
    {
        $this->postJson('/api/login', [])->assertUnprocessable();
        $this->assertAuthEvent('auth.login', 'rejected', 422);

        $this->postJson('/api/register', ['name' => 'Incomplete'])->assertUnprocessable();
        $this->assertAuthEvent('auth.register', 'rejected', 422);

        $user = $this->user('audit-invalid-password-change@example.test');
        $token = $user->createToken('audit-invalid-password-change')->plainTextToken;
        $this->withToken($token)->postJson('/api/change-password', [])->assertUnprocessable();
        $this->assertAuthEvent('auth.change_password', 'rejected', 422, (int) $user->getKey());

        Http::assertSentCount(3);
    }

    public function test_login_rate_limit_rejection_is_recorded_without_account_identifier(): void
    {
        $ipKey = 'auth-login-ip:'.hash('sha256', (string) request()->ip());
        RateLimiter::hit($ipKey, 60);
        for ($attempt = 0; $attempt < 120; $attempt++) {
            RateLimiter::hit($ipKey, 60);
        }

        $this->postJson('/api/login', [
            'email' => 'rate-limited@example.test',
            'password' => 'synthetic-password',
        ])->assertTooManyRequests();

        $this->assertAuthEvent('auth.login', 'rejected', 429);
        Http::assertSentCount(1);

        // RateLimiter uses the shared cache across feature-test classes. Do not
        // leak this deliberate exhausted bucket into unrelated account tests.
        RateLimiter::clear($ipKey);
    }
}
