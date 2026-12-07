<?php

namespace Tests\Feature;

use Illuminate\Support\Facades\Http;
use Illuminate\Support\Facades\RateLimiter;
use Tests\TestCase;

class SupabaseAuthProxyTest extends TestCase
{
    private const EMAIL = 'android-throttle@example.test';
    private const IP = '203.0.113.10';
    private const AUTH_USER_ID = '8e2f9d11-23b4-4c55-8c67-8f9e0a1b2c3d';
    private const AUTH_SESSION_ID = '10000000-0000-4000-8000-000000000501';

    protected function setUp(): void
    {
        parent::setUp();
        config([
            'tacru.supabase_url' => 'https://tacresq-test.supabase.co',
            'tacru.supabase_publishable_key' => 'sb_publishable_test_key',
            'tacru.supabase_secret_key' => 'sb_secret_test_key',
        ]);
        RateLimiter::clear($this->accountKey(self::EMAIL, self::IP));
        RateLimiter::clear($this->ipKey(self::IP));
    }

    public function test_successful_login_returns_supabase_session_and_records_metadata_only(): void
    {
        $accessToken = $this->syntheticAccessToken(self::AUTH_USER_ID, self::AUTH_SESSION_ID);
        Http::fake(function ($request) use ($accessToken) {
            if (str_contains($request->url(), '/auth/v1/token?grant_type=password')) {
                return Http::response([
                    'access_token' => $accessToken,
                    'refresh_token' => 'supabase-refresh-token',
                    'user' => ['id' => self::AUTH_USER_ID],
                ], 200, ['sb-request-id' => 'provider-request-1']);
            }
            if (str_contains($request->url(), '/rest/v1/api_operation_logs')) {
                return Http::response([], 201);
            }
            return Http::response([], 404);
        });

        $response = $this->withHeaders($this->trustedHeaders())
            ->postJson('/api/supabase/auth/login', [
                'email' => self::EMAIL,
                'password' => 'correct-password',
            ]);

        $response->assertOk()
            ->assertJsonPath('access_token', $accessToken)
            ->assertJsonPath('refresh_token', 'supabase-refresh-token')
            ->assertHeader('Cache-Control', 'no-store, private');

        Http::assertSent(fn ($request) =>
            str_contains($request->url(), '/auth/v1/token?grant_type=password')
            && $request->hasHeader('apikey', 'sb_publishable_test_key')
            && ! $request->hasHeader('Authorization')
            && $request['email'] === self::EMAIL
            && $request['password'] === 'correct-password'
        );

        Http::assertSent(fn ($request) =>
            str_contains($request->url(), '/rest/v1/api_operation_logs')
            && ($request['provider'] ?? null) === 'supabase'
            && ($request['operation'] ?? null) === 'auth.sign_in_with_password'
            && ($request['outcome'] ?? null) === 'success'
            && ($request['actor_auth_user_id'] ?? null) === self::AUTH_USER_ID
            && ($request['auth_session_id'] ?? null) === self::AUTH_SESSION_ID
            && ! array_key_exists('ip_address', $request->data())
            && ! array_key_exists('email', $request->data())
            && ! array_key_exists('password', $request->data())
            && ! array_key_exists('access_token', $request->data())
            && ! array_key_exists('refresh_token', $request->data())
        );
        Http::assertSentCount(2); // Auth password grant plus the separate metadata-only audit write; no /auth/v1/user round-trip.

    }

    public function test_successful_login_does_not_attribute_a_mismatched_token_subject(): void
    {
        $accessToken = $this->syntheticAccessToken(
            '10000000-0000-4000-8000-000000000599',
            self::AUTH_SESSION_ID,
        );

        Http::fake(function ($request) use ($accessToken) {
            if (str_contains($request->url(), '/auth/v1/token?grant_type=password')) {
                return Http::response([
                    'access_token' => $accessToken,
                    'refresh_token' => 'supabase-refresh-token',
                    'user' => ['id' => self::AUTH_USER_ID],
                ], 200);
            }
            if (str_contains($request->url(), '/rest/v1/api_operation_logs')) {
                return Http::response([], 201);
            }
            return Http::response([], 404);
        });

        $this->withHeaders($this->trustedHeaders())
            ->postJson('/api/supabase/auth/login', [
                'email' => self::EMAIL,
                'password' => 'correct-password',
            ])
            ->assertOk();

        Http::assertSent(fn ($request) =>
            str_contains($request->url(), '/rest/v1/api_operation_logs')
            && ($request['operation'] ?? null) === 'auth.sign_in_with_password'
            && ($request['outcome'] ?? null) === 'success'
            && ($request['actor_auth_user_id'] ?? null) === null
            && ($request['auth_session_id'] ?? null) === null
        );
    }

    public function test_five_invalid_password_attempts_are_allowed_then_the_sixth_is_throttled(): void
    {
        $authCalls = 0;
        Http::fake(function ($request) use (&$authCalls) {
            if (str_contains($request->url(), '/auth/v1/token?grant_type=password')) {
                $authCalls++;
                return Http::response(['msg' => 'Invalid login credentials'], 400);
            }
            if (str_contains($request->url(), '/rest/v1/api_operation_logs')) {
                return Http::response([], 201);
            }
            return Http::response([], 404);
        });

        for ($attempt = 0; $attempt < 5; $attempt++) {
            $this->withHeaders($this->trustedHeaders())
                ->postJson('/api/supabase/auth/login', ['email' => self::EMAIL, 'password' => 'wrong-password'])
                ->assertUnauthorized();
        }

        $this->withHeaders($this->trustedHeaders())
            ->postJson('/api/supabase/auth/login', ['email' => self::EMAIL, 'password' => 'wrong-password'])
            ->assertTooManyRequests()
            ->assertHeader('Retry-After');

        $this->assertSame(5, $authCalls);
        $this->assertSame(5, RateLimiter::attempts($this->accountKey(self::EMAIL, self::IP)));
    }

    public function test_account_source_bucket_does_not_lock_the_same_email_from_a_different_source(): void
    {
        $authCalls = 0;
        Http::fake(function ($request) use (&$authCalls) {
            if (str_contains($request->url(), '/auth/v1/token?grant_type=password')) {
                $authCalls++;
                return Http::response(['msg' => 'Invalid login credentials'], 400);
            }
            if (str_contains($request->url(), '/rest/v1/api_operation_logs')) {
                return Http::response([], 201);
            }
            return Http::response([], 404);
        });

        for ($attempt = 0; $attempt < 5; $attempt++) {
            $this->withHeaders($this->trustedHeaders(self::IP))
                ->postJson('/api/supabase/auth/login', ['email' => self::EMAIL, 'password' => 'wrong-password'])
                ->assertUnauthorized();
        }

        $this->withHeaders($this->trustedHeaders('198.51.100.25'))
            ->postJson('/api/supabase/auth/login', ['email' => self::EMAIL, 'password' => 'wrong-password'])
            ->assertUnauthorized();

        $this->assertSame(6, $authCalls);
    }

    public function test_missing_trusted_client_ip_fails_closed_without_calling_supabase(): void
    {
        Http::fake();
        $this->postJson('/api/supabase/auth/login', [
            'email' => self::EMAIL,
            'password' => 'correct-password',
        ])->assertServiceUnavailable();

        Http::assertNotSent(fn ($request) =>
            str_contains($request->url(), '/auth/v1/token?grant_type=password')
        );
    }

    public function test_upstream_retry_after_is_forwarded_and_does_not_count_a_bad_password(): void
    {
        Http::fake(function ($request) {
            if (str_contains($request->url(), '/auth/v1/token?grant_type=password')) {
                return Http::response(['msg' => 'over_request_rate_limit'], 429, ['Retry-After' => '120']);
            }
            if (str_contains($request->url(), '/rest/v1/api_operation_logs')) {
                return Http::response([], 201);
            }
            return Http::response([], 404);
        });

        $this->withHeaders($this->trustedHeaders())
            ->postJson('/api/supabase/auth/login', ['email' => self::EMAIL, 'password' => 'any-password'])
            ->assertTooManyRequests()
            ->assertHeader('Retry-After', '120');

        $this->assertSame(0, RateLimiter::attempts($this->accountKey(self::EMAIL, self::IP)));
    }

    public function test_successful_login_clears_the_account_source_failure_bucket(): void
    {
        $accountKey = $this->accountKey(self::EMAIL, self::IP);
        for ($attempt = 0; $attempt < 4; $attempt++) {
            RateLimiter::hit($accountKey, 900);
        }

        Http::fake(function ($request) {
            if (str_contains($request->url(), '/auth/v1/token?grant_type=password')) {
                return Http::response([
                    'access_token' => 'fresh-access-token',
                    'refresh_token' => 'fresh-refresh-token',
                    'user' => ['id' => '8e2f9d11-23b4-4c55-8c67-8f9e0a1b2c3d'],
                ], 200);
            }
            if (str_contains($request->url(), '/rest/v1/api_operation_logs')) {
                return Http::response([], 201);
            }
            return Http::response([], 404);
        });

        $this->withHeaders($this->trustedHeaders())
            ->postJson('/api/supabase/auth/login', ['email' => self::EMAIL, 'password' => 'correct-password'])
            ->assertOk();

        $this->assertSame(0, RateLimiter::attempts($accountKey));
    }

    public function test_source_ceiling_blocks_before_forwarding_to_supabase(): void
    {
        $ipKey = $this->ipKey(self::IP);
        for ($attempt = 0; $attempt < 120; $attempt++) {
            RateLimiter::hit($ipKey, 60);
        }

        Http::fake();
        $this->withHeaders($this->trustedHeaders())
            ->postJson('/api/supabase/auth/login', ['email' => self::EMAIL, 'password' => 'any-password'])
            ->assertTooManyRequests()
            ->assertHeader('Retry-After');

        Http::assertNotSent(fn ($request) =>
            str_contains($request->url(), '/auth/v1/token?grant_type=password')
        );
    }

    private function syntheticAccessToken(string $userId, string $sessionId): string
    {
        $header = rtrim(strtr(base64_encode(json_encode(['alg' => 'HS256', 'typ' => 'JWT'], JSON_THROW_ON_ERROR)), '+/', '-_'), '=');
        $payload = rtrim(strtr(base64_encode(json_encode([
            'sub' => $userId,
            'session_id' => $sessionId,
            'exp' => time() + 300,
        ], JSON_THROW_ON_ERROR)), '+/', '-_'), '=');

        return $header.'.'.$payload.'.'.rtrim(strtr(base64_encode('synthetic'), '+/', '-_'), '=');
    }

    private function trustedHeaders(string $ip = self::IP): array
    {
        return ['CF-Connecting-IP' => $ip];
    }

    private function ipKey(string $ip): string
    {
        return 'supabase-auth-login-ip:' . hash('sha256', $ip);
    }

    private function accountKey(string $email, string $ip): string
    {
        return 'supabase-auth-login-account:' . hash('sha256', strtolower(trim($email)) . '|' . $ip);
    }
}
