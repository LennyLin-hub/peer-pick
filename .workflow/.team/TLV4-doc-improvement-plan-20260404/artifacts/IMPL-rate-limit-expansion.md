## Summary

Expanded the existing `LoginRateLimitInterceptor` to cover `POST /voucher-order/seckill/{id}` with stricter endpoint-scoped limits while preserving the existing `/user/code` and `/user/login` protection.

## Changes

- kept the existing interceptor/config pattern instead of introducing a new rate-limit subsystem
- added rule-based limits for:
  - `/user/code` per IP
  - `/user/login` per IP
  - `/voucher-order/seckill/{id}` per IP and per user
- made reject responses explicit and returned HTTP 429 JSON failures
- added warn logs with rule, URI, IP, user id, observed count, and reject reason
- reordered MVC interceptors so `RefreshTokenInterceptor` runs before the rate limiter, allowing user-scoped seckill checks to read `UserHolder`

## Verification

- `mvn -Dtest=LoginRateLimitInterceptorTest,ControllerDelegationTest test`

## Notes

- The provided task/session metadata did not match an on-disk workflow session, so this artifact was written into the active session at `.workflow/.team/TLV4-doc-improvement-plan-20260404/`.
