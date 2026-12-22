# Moving the group module into this repository

The full guide with the reasons: `../sharewise/docs/moving/README.md`. This is the checklist for **group**.

- [ ] Set up once: both repositories side by side, `git config core.hooksPath .githooks`, `docker compose up -d db keycloak rabbitmq` in `sharewise`.
- [ ] The messages of this service read in `../sharewise/docs/specs/2026-12-20-microservices-tooling/messages.md` (agreed 21.12); a change goes there by pull request, with the other side's yes.
  - publishes: the 10 group events (with groupName, and activeMembers on close, reopen, archive); GroupFacts replies; ConfirmZeroBalance (the saga); MembershipChangeRefused
  - consumes: CheckExpense, CheckPayment; the saga replies ZeroBalanceConfirmed, BalanceNotZero, NotYet; ExpenseRejected (to clean the approval list)
- [ ] The module's packages copied from `../sharewise/backend/src/main/java/de/hsh/favs/sharewise/group/` into `src/main/java/de/hsh/favs/sharewise/group/`, the tests likewise, what it uses from `shared` copied in.
- [ ] Its migrations from `../sharewise/backend/src/main/resources/db/migration/group/` into `src/main/resources/db/migration/` (after `V1`, numbers kept).
- [ ] Every call across the module border replaced (a command and reply, a read copy, or the page asking through the gateway); every event for others sent with `Outbox`; every listener for others' events a `MessageHandler`, its type under `sharewise.messaging.consumes`.
- [ ] A change to this service's HTTP paths (e.g. 202 instead of 201): a pull request to `../sharewise/docs/api/openapi.yaml` first, the gateway's contract for all services.
- [ ] The ping example removed (`PingService`, `PingHandler`, `PingRoundTripTest`, `group.pinged`).
- [ ] `./mvnw verify` green, pull request, merged.
- [ ] In `sharewise`, one pull request: the modulith side, the module deleted from `backend/` **except its migrations** (without them the modulith does not start on production's database) and the `api` types others still listen to (move guide, step 7), the tag in `deploy/services/services.env`, the compose entries, the gateway route; the e2e run green.
- [ ] After that merge: the `production-reset` workflow (app data reset, logins kept).

group is the busiest service: the facts replies, the approval list and the saga (architecture design, sections 4 and 5). Agree on the saga messages with settlement before building them.

## Still missing (22.12)

- Nothing answers `group.check-expense` and `group.check-payment` yet, neither here nor in the modulith. expense and settlement cannot go live before something does: agree with them who builds it and where.
- `group.created` is agreed but not sent yet (`GroupOutboxListener` in the modulith); expense and settlement need it for their read copies.
- The lookup for the invite form (`GET /users/lookup`, architecture design, section 3) is not in `openapi.yaml` yet: agree on it with account.
