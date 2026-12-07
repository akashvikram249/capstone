# Changelog

## US-107 List recent runs with GET /api/runs

- Add `GET /api/runs` to list the most recent runs newest first as `{"runs":[...]}`.
- Add optional `limit` query parameter (whole number 1 to 100, default 20); invalid values return 400 with `{"error":"limit must be a whole number from 1 to 100."}`.
- Return 405 with `Allow: GET, POST` for other methods on `/api/runs`; `POST /api/runs` is unchanged.
- Add unit and HTTP tests and document the endpoint in the README.

## US-102 dashboard capstone

- Replace the OpenAPI documentation generator with the Caseflow test management dashboard.
- Add Java 17 HTTP server and simulated asynchronous test runner.
- Add browser UI for case management, search/filter, run status, and execution reports.
- Store case and report data in local storage and use a demo-only login gate.
- Add Maven tests, GitHub Actions CI, and Copilot workflow helpers.
- Add an eight-phase Copilot SDLC pipeline with a coordinating orchestrator and phase-specific agents, prompts, and skills.
