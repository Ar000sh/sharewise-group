# Moving the group module into this repository

The full guide with the reasons: `../sharewise/docs/moving/README.md`. This is the checklist for **group**.

- [x] Set up once: both repositories side by side, `git config core.hooksPath .githooks`, `docker compose up -d db keycloak rabbitmq` in `sharewise`.
- [x] The messages of this service read in `../sharewise/docs/specs/2026-12-20-microservices-tooling/messages.md` (agreed 21.12); a change goes there by pull request, with the other side's yes.
  - publishes: the 10 group events (with groupName, and activeMembers on close, reopen, archive); GroupFacts replies; ConfirmZeroBalance (the saga); MembershipChangeRefused
  - consumes: CheckExpense, CheckPayment; the saga replies ZeroBalanceConfirmed, BalanceNotZero, NotYet; ExpenseRejected (to clean the approval list)
- [x] The module's packages copied from `../sharewise/backend/src/main/java/de/hsh/favs/sharewise/group/` into `src/main/java/de/hsh/favs/sharewise/group/`, the tests likewise, what it uses from `shared` copied in.
- [x] Its migrations from `../sharewise/backend/src/main/resources/db/migration/group/` into `src/main/resources/db/migration/` (after `V1`, numbers kept). `V208` is left out: the library's `processed_messages` replaces it.
- [x] Every call across the module border replaced (a command and reply, a read copy, or the page asking through the gateway); every event for others sent with `Outbox`; every listener for others' events a `MessageHandler`, its type under `sharewise.messaging.consumes`.
- [x] A change to this service's HTTP paths (e.g. 202 instead of 201): a pull request to `../sharewise/docs/api/openapi.yaml` first, the gateway's contract for all services.
- [x] The ping example removed (`PingService`, `PingHandler`, `PingRoundTripTest`, `group.pinged`).
- [x] `./mvnw verify` green, pull request, merged.
- [x] In `sharewise`, one pull request: the modulith side, the module deleted from `backend/` **except its migrations** (without them the modulith does not start on production's database) and the `api` types others still listen to (move guide, step 7), the tag in `deploy/services/services.env`, the compose entries, the gateway route; the e2e run green.
- [x] After that merge: the `production-reset` workflow (app data reset, logins kept).

group is the busiest service: the facts replies, the approval list and the saga (architecture design, sections 4 and 5). Agree on the saga messages with settlement before building them.

## Two stages (01.01)

The design and its reasons: `../sharewise/docs/specs/2027-01-01-move-group/design.md`.

1. **The move (this checklist).** The service behaves like the module did. Leaving, removing and archiving still trust the balance flag, fed by the transitional `settlement.member-balance-status-changed`. The pull request in `sharewise` waits until expense and settlement are live, because in the modulith both call the group module directly.
2. **The saga.** Leaving, removing and archiving ask settlement (`settlement.confirm-zero-balance`) and answer 202; how it works: `README.md`. It goes live with the pull request in `sharewise` that brings the contract, the frontend and the new `GROUP_TAG`.

## Still missing

- settlement stops sending `settlement.member-balance-status-changed`; then `MemberBalanceStatusChangedHandler` and its entry under `consumes` go.
- One release after the saga: a migration that drops `memberships.has_zero_balance` and `balance_status_at`. They stay until then, so the saga can be rolled back.
