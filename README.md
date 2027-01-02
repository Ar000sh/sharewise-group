# sharewise-group

The **group** service of ShareWise ("shared expenses made simple"), moved out of the modulith in [`Ar000sh/sharewise`](https://github.com/Ar000sh/sharewise). Port **8082**, database `sharewise_group`, image `ghcr.io/ar000sh/sharewise-group`.

It owns groups, memberships and invitations, and answers the other services' questions about them:

| | |
|---|---|
| HTTP | `/groups` with members, invitations and lifecycle, `/invitations`; the contract is `docs/api/openapi.yaml` in `sharewise` |
| Answers | `group.check-expense` (expense) and `group.check-payment` (settlement) with the group's facts |
| Asks | settlement with `settlement.confirm-zero-balance` before somebody leaves, is removed, or the group is archived (the saga, see below) |
| Sends | `group.created`, `group.member-joined`, `-promoted`, `-left`, `-removed`, `group.invitation-declined`, `group.closed-for-settlement`, `group.reopened`, `group.archived`, `group.membership-change-refused` |
| Receives | `expense.rejected` (to clean the approval list); settlement's answers `group.zero-balance-confirmed`, `group.balance-not-zero`, `group.not-yet`; `settlement.member-balance-status-changed` is accepted and ignored until settlement stops sending it |

## The saga

Only settlement knows whether a balance is 0 (R11, L4), so leaving, removing and archiving are checked before they happen:

1. `POST /groups/{id}/leave` applies group's own rules, sets the member to `LEAVING`, asks settlement and answers 202. The question names the **approved bookings** that involve the person: expenses group has said yes to and settlement may not have booked yet.
2. The answer completes the change or refuses it; a refusal reaches the person's inbox through `group.membership-change-refused`.
3. Without an answer the change is refused after 30 s (`MembershipChangeScheduler`).

Everything that touches the saga locks the group row first. That is why an expense approved at the moment somebody leaves is either in the question, or is answered with "not an active member".

What is done and what is left of the move: [`docs/MOVING.md`](docs/MOVING.md). The design: `docs/specs/2027-01-01-move-group/design.md` in `sharewise`.

## Set up

```sh
# next to the sharewise repository: CLAUDE.md and the docs read ../sharewise
git clone https://github.com/Ar000sh/sharewise.git
git clone https://github.com/Ar000sh/sharewise-group.git
cd sharewise-group && git config core.hooksPath .githooks
cd ../sharewise && docker compose up -d db keycloak rabbitmq
```

## Commands

```sh
./mvnw verify              # all tests (Docker must run), formatter, layer rules
./mvnw spring-javaformat:apply
./mvnw spring-boot:run     # on port 8082, against the local Postgres, Keycloak and RabbitMQ
```
