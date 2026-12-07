# Caseflow — UI Test Case Management Dashboard

A Java 17 capstone demo for managing UI test cases and viewing execution results.

## What it does

- Shows test cases by name, module, priority, status, and last result.
- Searches cases and filters by module, priority, and status.
- Creates and edits test cases with required-field validation and unique IDs.
- Confirms before deletion and keeps existing run reports.
- Simulates asynchronous test runs that finish Passed or Failed.
- Stores cases and reports in browser local storage.
- Shows reports with status, duration, execution time, and simulated failure details.
- Filters report history by All, Passed, or Failed in the current page; the filter is not saved.

## Important demo limitations

- The sign-in screen is a demo gate, not real authentication. Any non-empty name works.
- The runner is simulated. It does not launch a browser or run Selenium/Playwright tests.
- Cases and reports live only in the current browser profile. Clearing browser data removes them.
- Structurally invalid saved report data is reported without automatic repair or deletion.
- Selecting Pass/Fail is only for demonstrating the two report outcomes.

## Requirements

- Java 17
- Maven 3.8+

## Run locally

```sh
mvn test
mvn exec:java
```

Open [http://localhost:8080](http://localhost:8080), enter any display name, and start exploring. Override the port with `mvn exec:java -Dexec.args="8090"` or set `PORT`.

## API

### GET /api/runs

Lists the most recent test runs, newest first. Each item has the same fields as `GET /api/runs/{id}`: `id`, `caseId`, `title`, `status`, `durationMs`, `timestamp`, and `failureDetails`.

- Without `limit`, at most 20 runs are returned (default 20).
- The optional `limit` query parameter accepts a whole number from 1 to 100 (maximum 100). Leading zeros are accepted (`limit=05` is 5) and percent-encoded digits are decoded once (`limit=%35` is 5). Signs, spaces, decimals, non-ASCII digits, an empty value, and repeated `limit` parameters are rejected. Other query parameters are ignored.
- With no runs yet, the response is `200` with `{"runs":[]}`.
- Responses use `Content-Type: application/json; charset=utf-8` and `Cache-Control: no-store`.

Example:

```sh
curl "http://localhost:8080/api/runs?limit=2"
```

```json
{"runs":[{"id":"6f1c2d3e-0000-4000-8000-000000000002","caseId":"TC-2","title":"Checkout","status":"Failed","durationMs":1400,"timestamp":"2024-01-01T00:00:01.500Z","failureDetails":"Simulated UI assertion failed. Review the test steps and expected result."},{"id":"6f1c2d3e-0000-4000-8000-000000000001","caseId":"TC-1","title":"Sign in","status":"Passed","durationMs":1400,"timestamp":"2024-01-01T00:00:00Z","failureDetails":""}]}
```

Errors:

- An invalid `limit` returns `400` with `{"error":"limit must be a whole number from 1 to 100."}`.
- Methods other than `GET` and `POST` on `/api/runs` return `405` with the header `Allow: GET, POST` and the body `{"error":"Use the GET, POST method for this endpoint."}`. A `HEAD` request gets the `405` status and `Allow` header with no body.
- `POST /api/runs` is unchanged and ignores any query string.

Notes:

- Clients should compare `timestamp` values as instants, not as strings: for example `2024-01-01T00:00:00.500Z` is later than `2024-01-01T00:00:00Z` even though it sorts before it as text.
- The server binds to all network interfaces, and this endpoint lists every run ID, so any listed ID can be fetched with `GET /api/runs/{id}`. The demo has no authentication.
- No CORS header is sent.
- Residual risks: runs are kept in memory and never cleaned up, and every `GET /api/runs` copies and sorts all runs. Retention is out of scope for this story.

## Test

```sh
mvn test
```

The tests cover execution state transitions, server endpoints, validation errors, missing runs, and static page delivery. GitHub Actions runs `mvn verify` for pushes to `main` and pull requests.

## Project guide

- [requirements.md](requirements.md) — user story and acceptance criteria
- [architecture.md](architecture.md) — components, data flow, API, and scope boundaries
- [design-review.md](design-review.md) — reviewed decisions and limitations
- [impl-plan.md](impl-plan.md) — dependency-ordered delivery plan
- [SDLC-PIPELINE.md](SDLC-PIPELINE.md) — guided eight-phase Copilot SDLC cycle and approval gates
- [CHANGELOG.md](CHANGELOG.md) — project changes
- [.github/PULL_REQUEST_TEMPLATE.md](.github/PULL_REQUEST_TEMPLATE.md) — PR description and reviewer checklist

## Copilot helpers

Select **SDLC Orchestrator** in Copilot Chat to guide work from a user story through PR preparation. The orchestrator delegates each phase to its own specialist agent, prompt, and skill:

1. Requirements
2. Architecture
3. Design review
4. Implementation planning
5. Implementation
6. Code review
7. Verification
8. PR preparation

The orchestrator pauses at human approval gates. It does not commit, push, deploy, or open a PR without your explicit approval. See [SDLC-PIPELINE.md](SDLC-PIPELINE.md) for phase details and direct invocation instructions. The separate Dashboard Reviewer is a read-only reviewer for US-102-specific dashboard changes.

Two workspace hooks are configured in [.github/hooks/hooks.json](.github/hooks/hooks.json): SessionStart prints concise SDLC/repository context; PostToolUse runs Maven tests when the pending Java/dashboard source snapshot changes. The test hook runs Maven and may take a little time; repeated tool calls with the same source snapshot are skipped.
