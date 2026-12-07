# Changelog

## KAN-1 / US-107 list recent runs

- Add `GET /api/runs`, which returns `{"runs":[<items>]}` with the most recently started runs first (default 20, optional `limit` from 1 to 100).
- An invalid `limit` returns 400 with `{"error":"limit must be a whole number from 1 to 100."}`.
- Methods other than GET and POST on `/api/runs` return 405 with `Allow: GET, POST`. `POST /api/runs` is unchanged.
- Add `ExecutionService.list(int limit)` and unit tests for ordering, limits, invalid limits, the empty list and the 405 case.
- Document the endpoint in the README.

## US-102 dashboard capstone

- Replace the OpenAPI documentation generator with the Caseflow test management dashboard.
- Add Java 17 HTTP server and simulated asynchronous test runner.
- Add browser UI for case management, search/filter, run status, and execution reports.
- Store case and report data in local storage and use a demo-only login gate.
- Add Maven tests, GitHub Actions CI, and Copilot workflow helpers.
- Add an eight-phase Copilot SDLC pipeline with a coordinating orchestrator and phase-specific agents, prompts, and skills.
