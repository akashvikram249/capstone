# Changelog

## US-107 List recent runs with GET /api/runs

- Add `GET /api/runs` returning `{"runs":[...]}` newest first by start instant (ties: reverse creation order), default 20 runs, optional `limit` from 1 to 100.
- Invalid or repeated `limit` returns 400 with `{"error":"limit must be a whole number from 1 to 100."}`.
- Methods other than GET and POST on `/api/runs` return 405 with `Allow: GET, POST`; `POST /api/runs` is unchanged.
- Add `ExecutionService.listRecent(int)` and an injectable clock for tests; document the endpoint in README and architecture.

## US-102 dashboard capstone

- Replace the OpenAPI documentation generator with the Caseflow test management dashboard.
- Add Java 17 HTTP server and simulated asynchronous test runner.
- Add browser UI for case management, search/filter, run status, and execution reports.
- Store case and report data in local storage and use a demo-only login gate.
- Add Maven tests, GitHub Actions CI, and Copilot workflow helpers.
- Add an eight-phase Copilot SDLC pipeline with a coordinating orchestrator and phase-specific agents, prompts, and skills.
