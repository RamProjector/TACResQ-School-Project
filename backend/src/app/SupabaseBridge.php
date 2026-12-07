<?php

namespace App;

use Illuminate\Support\Facades\Http;
use Illuminate\Support\Str;
use Throwable;

final class SupabaseBridge
{

    /**
     * Forward Android password sign-in to Supabase Auth without creating a
     * Laravel/Sanctum identity. Credentials are never written to audit records.
     *
     * @return array{status:int,body:?array,retry_after:?string}
     */
    public function signInWithPassword(string $email, string $password): array
    {
        // Do not allow a reused request/test context to carry a stale identity
        // into a public password-grant audit record.
        request()->attributes->set('auth_user_id', null);
        request()->attributes->set('auth_session_id', null);

        $startedAt = hrtime(true);
        $baseUrl = rtrim((string) config('tacru.supabase_url'), '/');
        $publishableKey = (string) config('tacru.supabase_publishable_key');

        $record = function (
            string $outcome,
            int $status,
            ?string $providerRequestId = null,
            ?string $errorCode = null,
        ) use ($startedAt): void {
            app(ApiOperationAuditLogger::class)->record(
                'supabase',
                'auth.sign_in_with_password',
                $outcome,
                $status,
                (int) ((hrtime(true) - $startedAt) / 1_000_000),
                $providerRequestId,
                $errorCode,
                $this->correlationId(),
            );
        };

        if ($baseUrl === '' || $publishableKey === '') {
            $record('failure', 503, null, 'supabase_auth_not_configured');
            return ['status' => 503, 'body' => null, 'retry_after' => null];
        }

        try {
            $response = Http::acceptJson()
                ->asJson()
                ->withHeaders(['apikey' => $publishableKey])
                ->connectTimeout(2)
                ->timeout(8)
                ->post($baseUrl . '/auth/v1/token?grant_type=password', [
                    'email' => $email,
                    'password' => $password,
                ]);

            $body = $response->successful() ? $response->json() : null;
            $validSession = $response->successful()
                && is_array($body)
                && is_string($body['access_token'] ?? null)
                && trim($body['access_token']) !== '';
            $status = $validSession
                ? $response->status()
                : ($response->successful() ? 502 : $response->status());
            $outcome = $validSession
                ? 'success'
                : (in_array($status, [400, 401, 403, 422], true) ? 'rejected' : 'failure');
            $errorCode = $validSession
                ? null
                : ($response->successful() ? 'invalid_session_response' : $this->providerErrorCode($response));

            // The Auth provider returned this token and user in the same
            // successful HTTPS password-grant response. Bind the audit actor
            // only when the token subject matches that provider-returned user
            // and its signed session_id is a valid UUID. Never use the submitted
            // email or decode a client-supplied token for this attribution.
            $authUserId = $validSession && is_array($body['user'] ?? null)
                && is_string($body['user']['id'] ?? null)
                && Str::isUuid($body['user']['id'])
                    ? Str::lower($body['user']['id'])
                    : null;
            if ($authUserId !== null) {
                $authSessionId = $this->sessionIdFromVerifiedToken($body['access_token'], $authUserId);
                if ($authSessionId !== null) {
                    request()->attributes->set('auth_user_id', $authUserId);
                    request()->attributes->set('auth_session_id', $authSessionId);
                }
            }

            $record($outcome, $status, $this->providerRequestId($response), $errorCode);

            return [
                'status' => $status,
                'body' => $validSession ? $body : null,
                'retry_after' => $response->header('Retry-After'),
            ];
        } catch (\Throwable) {
            $record('timeout', 502, null, 'upstream_unavailable');
            return ['status' => 502, 'body' => null, 'retry_after' => null];
        }
    }

    /**
     * Validate the access token with Supabase Auth. Never decode an unverified
     * JWT or trust client-supplied role claims.
     */
    public function getUser(string $accessToken): ?array
    {
        $baseUrl = rtrim((string) config('tacru.supabase_url'), '/');
        $publishableKey = (string) config('tacru.supabase_publishable_key');

        if ($baseUrl === '' || $publishableKey === '' || trim($accessToken) === '') {
            return null;
        }

        $startedAt = hrtime(true);
        try {
            $response = Http::acceptJson()
                ->withHeaders($this->callerHeaders($publishableKey, $accessToken))
                ->connectTimeout(2)
                ->timeout(5)
                ->get($baseUrl.'/auth/v1/user');

            $status = $response->status();
            $user = $response->successful() ? $response->json() : null;
            if (is_array($user) && is_string($user['id'] ?? null) && Str::isUuid($user['id'])) {
                request()->attributes->set('auth_user_id', $user['id']);
                // Auth /user has validated this exact bearer token. Only now
                // decode its signed session_id claim, and require its sub to
                // match the verified Auth response before recording it.
                request()->attributes->set(
                    'auth_session_id',
                    $this->sessionIdFromVerifiedToken($accessToken, $user['id']),
                );
            }

            app(ApiOperationAuditLogger::class)->record(
                'supabase',
                'auth.get_user',
                $status >= 500 || $status === 429 ? 'failure' : ($response->successful() ? 'success' : 'rejected'),
                $status,
                (int) ((hrtime(true) - $startedAt) / 1_000_000),
                $this->providerRequestId($response),
                $this->providerErrorCode($response),
                $this->correlationId(),
            );

            if ($status >= 500 || $status === 429) {
                throw new \RuntimeException('Supabase Auth is temporarily unavailable.');
            }

            if (!$response->successful()) {
                return null;
            }

            return is_array($user) && is_string($user['id'] ?? null) ? $user : null;
        } catch (\RuntimeException $exception) {
            throw $exception;
        } catch (Throwable) {
            app(ApiOperationAuditLogger::class)->record(
                'supabase',
                'auth.get_user',
                'timeout',
                502,
                (int) ((hrtime(true) - $startedAt) / 1_000_000),
                null,
                'upstream_unavailable',
                $this->correlationId(),
            );
            throw new \RuntimeException('Supabase Auth is temporarily unavailable.');
        }
    }

    /**
     * Forward an allowlisted RPC using the caller's own JWT. No service-role
     * credential is used for the business operation; auth.uid() remains the
     * actual caller. A separate server-only credential writes audit metadata.
     *
     * @return array{status:int, body:mixed}
     */
    public function callRpc(string $accessToken, string $function, array $arguments): array
    {
        $allowlist = config('tacru.bridge_rpc_allowlist', []);
        if (!in_array($function, $allowlist, true)) {
            // Record rejected bridge RPC attempts without trusting arbitrary path
            // text as an operation name or forwarding it to PostgREST.
            $operation = preg_match('/^[A-Za-z][A-Za-z0-9_]{0,63}$/D', $function) === 1
                ? 'rpc.'.$function
                : 'rpc.invalid_name';
            app(ApiOperationAuditLogger::class)->record(
                'supabase',
                $operation,
                'rejected',
                404,
                0,
                null,
                'rpc_not_allowlisted',
                $this->correlationId(),
            );

            return ['status' => 404, 'body' => ['message' => 'RPC endpoint not found.']];
        }

        $baseUrl = rtrim((string) config('tacru.supabase_url'), '/');
        $publishableKey = (string) config('tacru.supabase_publishable_key');
        $startedAt = hrtime(true);

        try {
            $response = Http::acceptJson()
                ->asJson()
                ->withHeaders($this->callerHeaders($publishableKey, $accessToken))
                ->connectTimeout(2)
                ->timeout(8)
                // PostgREST RPC parameters must be a JSON object; PHP's empty
                // array would serialize as [], not the no-argument object.
                ->post($baseUrl.'/rest/v1/rpc/'.$function, $arguments === [] ? new \stdClass() : $arguments);

            $status = $response->status();
            app(ApiOperationAuditLogger::class)->record(
                'supabase',
                'rpc.'.$function,
                $status >= 500 || $status === 429 ? 'failure' : ($status >= 400 ? 'rejected' : 'success'),
                $status,
                (int) ((hrtime(true) - $startedAt) / 1_000_000),
                $this->providerRequestId($response),
                $this->providerErrorCode($response),
                $this->correlationId(),
            );

            return ['status' => $status, 'body' => $response->json()];
        } catch (Throwable) {
            app(ApiOperationAuditLogger::class)->record(
                'supabase',
                'rpc.'.$function,
                'timeout',
                502,
                (int) ((hrtime(true) - $startedAt) / 1_000_000),
                null,
                'upstream_unavailable',
                $this->correlationId(),
            );
            return ['status' => 502, 'body' => ['message' => 'Supabase is temporarily unavailable.']];
        }
    }

    /**
     * Extract only a provider-supplied machine error code. Never persist the
     * provider message, details, hint, request body, or response body: those
     * may contain user data or SQL fragments.
     */
    private function providerErrorCode(\Illuminate\Http\Client\Response $response): ?string
    {
        if ($response->successful()) {
            return null;
        }

        $body = $response->json();
        if (!is_array($body)) {
            return null;
        }

        $value = $body['code'] ?? $body['error_code'] ?? null;
        if (!is_string($value)) {
            return null;
        }

        $value = trim($value);
        return preg_match('/\\A[A-Za-z0-9_.:-]{1,80}\\z/D', $value) === 1
            ? $value
            : null;
    }

    /**
     * Supabase API Gateway returns sb-request-id on responses; it maps to the
     * provider log request_id and is the stable cross-service join key. The
     * x-request-id fallback supports self-hosted/reverse-proxy deployments.
     * Never accept a caller-supplied value for this provider identifier.
     */
    private function providerRequestId(\Illuminate\Http\Client\Response $response): ?string
    {
        $value = $response->header('sb-request-id');
        if (!is_string($value) || trim($value) === '') {
            $value = $response->header('x-request-id');
        }
        if (!is_string($value)) {
            return null;
        }

        // Provider response headers are still untrusted input. Reject malformed
        // values rather than stripping bytes (which could transform an injected
        // value into a different, apparently valid audit identifier).
        $value = trim($value);
        return preg_match('/\\A[A-Za-z0-9][A-Za-z0-9._:-]{0,127}\\z/D', $value) === 1
            ? $value
            : null;
    }

    /**
     * Extract the signed Auth session claim only from a token returned by a
     * successful Supabase password-grant response, or after /auth/v1/user has
     * validated a caller-supplied bearer token. This does not verify the JWT
     * locally and never trusts role/profile claims from its payload.
     */
    private function sessionIdFromVerifiedToken(string $accessToken, string $verifiedUserId): ?string
    {
        $parts = explode('.', $accessToken);
        if (count($parts) !== 3) {
            return null;
        }

        $payload = strtr($parts[1], '-_', '+/');
        $padding = strlen($payload) % 4;
        if ($padding !== 0) {
            $payload .= str_repeat('=', 4 - $padding);
        }

        $decoded = base64_decode($payload, true);
        if (!is_string($decoded)) {
            return null;
        }

        try {
            $claims = json_decode($decoded, true, 512, JSON_THROW_ON_ERROR);
        } catch (\JsonException) {
            return null;
        }

        if (!is_array($claims)
            || !is_string($claims['sub'] ?? null)
            || !hash_equals($verifiedUserId, $claims['sub'])) {
            return null;
        }

        $sessionId = $claims['session_id'] ?? null;
        return is_string($sessionId) && Str::isUuid($sessionId) ? $sessionId : null;
    }

    /**
     * Forward only syntactically valid W3C trace context. The value remains
     * caller-influenced observability metadata and is never used for identity.
     *
     * @return array<string, string>
     */
    private function callerHeaders(string $publishableKey, string $accessToken): array
    {
        $headers = [
            'apikey' => $publishableKey,
            'Authorization' => 'Bearer '.$accessToken,
        ];
        $traceparent = TraceContext::currentTraceparent();
        if ($traceparent !== null) {
            $headers['traceparent'] = $traceparent;
        }

        return $headers;
    }

    private function correlationId(): string
    {
        $value = request()->attributes->get('correlation_id');
        return is_string($value) && Str::isUuid($value) ? $value : (string) Str::uuid();
    }
}
