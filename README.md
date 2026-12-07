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

### GET /api/runs (US-107)

Lists the most recent test runs so you can see what has run without knowing each run ID.

- Returns `200` with `{"runs":[...]}`, newest first by run start instant. Runs that started at the same instant are ordered by reverse creation order.
- With no runs yet, the response is `{"runs":[]}`.
- Returns at most 20 runs by default. The optional `limit` query parameter accepts a whole number from 1 to 100, for example `GET /api/runs?limit=5`.
- `limit` must be digits only (leading zeros such as `05` are accepted). It may appear only once. Any other value (`0`, `101`, `abc`, `2.5`, `-1`, empty, repeated) returns `400` with exactly:

  ```json
  {"error":"limit must be a whole number from 1 to 100."}
  ```

- Other query parameters (for example `status`) are ignored.
- Methods other than GET and POST on `/api/runs` return `405` with the header `Allow: GET, POST`. `POST /api/runs` still starts a run exactly as before. `GET /api/runs/{id}` still looks up one run.
- Each item has the same fields as `GET /api/runs/{id}`.

Example response:

```json
{
  "runs": [
    {
      "id": "3f0c2a5e-6d1b-4c7e-9a52-0b7f1d2e8c41",
      "caseId": "TC-2",
      "title": "Checkout",
      "status": "Failed",
      "durationMs": 1400,
      "timestamp": "2024-01-01T00:00:00.500Z",
      "failureDetails": "Simulated UI assertion failed. Review the test steps and expected result."
    },
    {
      "id": "a7d94b10-2c3e-4f58-8e61-5d9c0f3b7a26",
      "caseId": "TC-1",
      "title": "Sign in",
      "status": "Passed",
      "durationMs": 1400,
      "timestamp": "2024-01-01T00:00:00Z",
      "failureDetails": ""
    }
  ]
}
```

Clients must compare `timestamp` values as instants (parse them), not as strings: `2024-01-01T00:00:00.500Z` is later than `2024-01-01T00:00:00Z` even though it sorts earlier as text.

Security and operational notes:

- The server binds to all network interfaces (wildcard bind), and there is no authentication. `GET /api/runs` lists every run ID, and any listed ID can be fetched through the existing run lookup. No CORS header is sent.
- Runs are kept in memory with no retention or cleanup, and each `GET /api/runs` copies and sorts all stored runs.
- Demo limitations still apply: the sign-in screen is not authentication, case and report data live in the browser's local storage, and test execution is simulated.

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
