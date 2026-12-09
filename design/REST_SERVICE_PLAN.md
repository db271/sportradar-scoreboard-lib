# Scoreboard REST Service: Plan

This document plans how to offer the scoreboard library as a REST service. It covers the
decisions already made, the target structure, the API, the risks to watch for, and how the
work is split into pull requests. The library design itself is in [`DESIGN.md`](DESIGN.md).

## 1. Context

The repository is a dependency-free Java 21 library: `Scoreboard`, the immutable `Match` and
`MatchId` records, the `MatchRepository` interface, typed exceptions and
`ScoreChangeListener`. The goal is to make it available over HTTP while keeping the library
itself reusable and free of dependencies.

The library already fits this well:

- `Match` is immutable, so it is safe to serialise and to share between request threads.
- The exceptions are typed, so each one maps to one HTTP status.
- `MatchRepository` lets us replace the in-memory storage with a database.
- `ScoreChangeListener` gives us push updates to clients.

### Decisions

| Question | Decision | Reasoning |
|----------|----------|-----------|
| How the service relates to the library | **Multi-module Maven**: `scoreboard-core` (today's code) and `scoreboard-service` | The library stays dependency-free and reusable. The service is a thin adapter on top of it. |
| Framework | **Spring Boot** | Mature and widely known. Gives us validation, ProblemDetail errors, Actuator, OpenAPI and virtual threads out of the box. |
| How a match is identified in URLs | **By team names**: `/matches/{home}/{away}` | The same key the library uses, so the library doesn't have to change. An opaque id remains a possible follow-up. |
| Extras in scope | **SSE live push, API-key auth on writes, Postgres persistence, Docker + CI** | Each one comes in its own PR. Small PRs may be combined. |

## 2. Target layout

```
pom.xml                         parent (packaging=pom): shared versions, plugins, enforcer, -Xlint
scoreboard-core/                today's src/, moved with git mv to keep history; no runtime dependencies
scoreboard-service/
  com.sportradar.scoreboard.service
    ScoreboardServiceApplication
    config/       ScoreboardConfig (a Scoreboard @Bean wired to a MatchRepository bean), SecurityConfig
    web/          MatchController, TeamController, MatchEventsController (SSE)
    web/dto/      StartMatchRequest, UpdateScoreRequest, MatchResponse, GoalsResponse (records)
    web/error/    ApiExceptionHandler (@RestControllerAdvice returning ProblemDetail, RFC 9457)
    events/       SseBroadcaster (implements ScoreChangeListener)
    persistence/  JdbcMatchRepository (implements MatchRepository)
```

## 3. API (v1)

| Method and path | Library call | Success | Errors |
|-----------------|--------------|---------|--------|
| `POST /api/v1/matches` `{homeTeam, awayTeam}` | `startMatch` | 201 + `Location` | 400 invalid input, 409 `TeamAlreadyPlayingException` |
| `GET /api/v1/matches` | `getSummary` | 200, sorted list | – |
| `GET /api/v1/matches/{home}/{away}` | `findMatch` (new, see PR 2) | 200 | 404 |
| `PUT /api/v1/matches/{home}/{away}/score` `{homeScore, awayScore}` | `updateScore` | 200 | 400, 404 `MatchNotFoundException` |
| `DELETE /api/v1/matches/{home}/{away}` | `finishMatch` | 200 + match with its final score | 404 |
| `GET /api/v1/teams/{team}/goals` | `getGoals` | 200 `{team, goals}` | 404 `TeamNotPlayingException` |
| `GET /api/v1/matches/events` | `ScoreChangeListener` | `text/event-stream` | – |

**Errors** are returned as `ProblemDetail`:

| Exception | Status |
|-----------|--------|
| `IllegalArgumentException`, Bean Validation failures | 400 |
| `MatchNotFoundException`, `TeamNotPlayingException` | 404 |
| `TeamAlreadyPlayingException` | 409 |
| Anything else | 500 with a generic message, so no stack traces leak |

**DTOs are kept separate from the domain records**, so the library can change without
breaking the JSON contract. `startOrder` is not exposed, because the order of the summary list
already carries that information.

## 4. Things to watch for

- **Team names in paths.** Clients must URL-encode them, for example `Côte%20d'Ivoire`. Spring
  rejects an encoded `/` (`%2F`) by default, so a `/` in a team name either gets a 400 or is
  documented as unsupported. Integration tests cover spaces, accents and different casing.
- **Concurrency across instances.** The `Scoreboard` lock only protects one JVM. **The service
  runs as a single instance**, and the README says so. Running more than one would need
  locking in the database (see PR 6) and a shared event bus for SSE.
- **Idempotency.** `PUT …/score` is idempotent, because scores are absolute. `POST` (start) is
  not: a retry gets a 409. A second `DELETE` gets a 404. All three are documented.
- **Listeners run on the caller's thread.** A slow SSE client must never slow down
  `updateScore`. The broadcaster hands each event to an executor, gives every emitter a
  timeout, and drops emitters that fail.
- **Virtual threads.** `spring.threads.virtual.enabled=true`. The library's
  `ReentrantReadWriteLock` works well with virtual threads, where `synchronized` could pin
  them.
- **Spring Boot version.** We use the latest stable Spring Boot release unless there is a
  reason to stay on 3.5.x.
- **Project rules.** CONTRIBUTING's "no runtime dependencies" rule applies to
  `scoreboard-core` only. The README gets a section on the service. AI.md gets the prompts
  for each PR.

## 5. Delivery plan

Each PR gets its own branch from `main`, is reviewed after it's opened, and is squash-merged
as described in [CONTRIBUTING.md](../CONTRIBUTING.md). Each PR updates README.md and AI.md for
its own part. PRs marked *small* may be combined with the PR next to them.

| # | Branch | Content |
|---|--------|---------|
| 0 | `docs/rest-service-plan` | This document. |
| 1 | `build/multi-module` | Parent POM; `git mv src scoreboard-core/src`; the core POM inherits from the parent. No behaviour change: all existing tests still pass. A GitHub Actions workflow runs `mvn verify` on JDK 21, so CI checks every later PR. *Small.* |
| 2 | `feat/core-find-match` | `Optional<Match> Scoreboard.findMatch(String home, String away)`, which takes the read lock and calls `repository.find(MatchId.of(...))`, plus tests. *Small; can be combined with PR 3.* |
| 3 | `feat/rest-api` | The `scoreboard-service` module: Spring Web, Validation, Actuator (health, info, metrics) and springdoc-openapi (`/swagger-ui.html`). Controllers, DTOs with Bean Validation (`@NotBlank`, `@PositiveOrZero`), `ApiExceptionHandler`, and an in-memory `Scoreboard` bean. Tests: `@WebMvcTest` for status codes and the error mapping, and one `@SpringBootTest` that runs the task's example scenario end to end over HTTP. |
| 4 | `feat/sse-events` | `SseBroadcaster` registers itself as a `ScoreChangeListener` and sends `score-changed` events `{previous, current}`, with async dispatch and clean-up of emitters that time out or fail. Optional: `match-started` and `match-finished` events, which would come from the service layer because the library listener only covers score changes. Tested by a client that reads the stream. |
| 5 | `feat/api-key-auth` | Spring Security. `POST`, `PUT` and `DELETE` need an `X-API-Key` header, which is read from configuration or the environment and compared in constant time. `GET`s and SSE stay public. Missing or wrong keys get 401. Swagger shows the security scheme. Tests cover both outcomes. *Small; can be combined with PR 4.* |
| 6 | `feat/jdbc-persistence` | `JdbcMatchRepository` (Spring `JdbcClient`) on Postgres, with a Flyway schema (see below). Profiles: `inmemory` (default) and `postgres`. Tests: Testcontainers Postgres, and `InMemoryMatchRepositoryTest` turned into a contract test that both implementations run. |
| 7 | `build/docker` | A multi-stage Dockerfile (layered Spring Boot jar, non-root user, `eclipse-temurin:21-jre`). A `docker-compose.yml` with the app, Postgres, and the API key from the environment. CI also builds the image. *Small; can be combined with PR 6.* |

### Persistence notes (PR 6)

- **Schema.** A table
  `live_match(home_key, away_key, home_team, away_team, home_score, away_score, start_order)`
  with primary key `(home_key, away_key)`, plus a unique `team_key` index in a helper table.
  The database then also enforces "one live match per team".
- **Restarts.** The `Scoreboard` constructor already seeds its start-order counter from
  `findAll()`, so the summary order stays correct after a restart.
- **The `MatchRepository` contract** asks for no locking of its own and safe concurrent reads.
  JDBC meets both, and each write runs in its own transaction.

## 6. Verification

- `mvn verify` at the root passes all core and service tests, locally and in CI.
- Run `mvn -pl scoreboard-service spring-boot:run` and replay the task scenario with curl:
  start the five matches, set their scores, then check that `GET /api/v1/matches` returns
  Uruguay–Italy, Spain–Brazil, Mexico–Canada, Argentina–Australia, Germany–France.
- Check the 400, 404 and 409 `ProblemDetail` bodies, and that a write without `X-API-Key`
  gets 401.
- Run `curl -N …/api/v1/matches/events` in one terminal while updating scores in another.
- Run `docker compose up`, restart the app, and check that the live matches are still there
  (`postgres` profile).
- `/actuator/health` reports `UP`, and `/swagger-ui.html` lists every endpoint.
