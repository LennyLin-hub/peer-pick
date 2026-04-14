# PLAN-001 Sharding Implementation Plan

## Planning Target

Start with sharding / distributed data preparation for voucher orders only. Keep the first increment small and executable inside the current single-datasource runtime. Operational enhancements are non-essential and remain out of scope.

## Why This First Increment

- `project_memory.md` now marks sharding / distributed data preparation as the next major backlog item after the Spring Boot 3, recovery, and cache/rate-limit work.
- `docs/hmdp-plus-checklist.md` recommends doing sharding preparation first, specifically shard key, global ID, routing abstraction, and shard-local consistency checks.
- `docs/hmdp-plus-upgrade-plan.md` frames sharding as the next production-grade capability for the order write path.

## Minimal First Increment

1. Fix the shard contract around `userId`.
2. Make order ID allocation compatible with shard routing.
3. Replace hard-coded single-table assumptions in voucher-order persistence with a routing seam.
4. Prepare shard-suffixed order and reconciliation tables in the current database.
5. Extend focused regression tests around routing and compensation parity.

This is intentionally not a full ShardingSphere or multi-datasource rollout. The goal is to make the order path shard-ready without destabilizing the rest of the repo.

## Dependency Order

1. `TASK-001`: shard contract and router API.
2. `TASK-002`: shard-aware order ID seam.
3. `TASK-003`: routed persistence plus shard DDL.
4. `TASK-004`: shard-local reconciliation and focused tests.

## Acceptance Criteria

- Order routing is deterministic and userId-based.
- Order creation and duplicate-order checks can resolve a single target shard.
- Order IDs remain globally unique and compatible with routing metadata.
- Voucher-order and reconciliation tables have shard-suffixed DDL in the repo.
- Voucher-order persistence and reconciliation paths stop assuming one physical table.
- Focused tests preserve existing duplicate-order and compensation behavior.

## Out Of Scope

- Buyer stats, reminders, pre-notice, marketing triggers, and any other operational enhancements.
- Kafka migration or broader message-governance work.
- Full multi-datasource deployment or production cutover scripts.
- Sharding every hotspot table in one wave.
