# sharewise-group

The **group** service of ShareWise ("shared expenses made simple"), moved out of the modulith in [`Ar000sh/sharewise`](https://github.com/Ar000sh/sharewise). Port **8082**, database `sharewise_group`, image `ghcr.io/ar000sh/sharewise-group`.

It owns groups, memberships and invitations, and answers the other services' questions about them:

| | |
|---|---|
| HTTP | `/groups` with members, invitations and lifecycle, `/invitations`; the contract is `docs/api/openapi.yaml` in `sharewise` |
| Answers | `group.check-expense` (expense) and `group.check-payment` (settlement) with the group's facts |
| Sends | `group.created`, `group.member-joined`, `-promoted`, `-left`, `-removed`, `group.invitation-declined`, `group.closed-for-settlement`, `group.reopened`, `group.archived` |
| Receives | `settlement.member-balance-status-changed`, until the saga replaces the balance flag |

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
