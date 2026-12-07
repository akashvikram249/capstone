# KAN-1 – Requirements

**Source:** Jira KAN-1, "List recent test runs with GET /api/runs" (Story, To Do). https://akashvikram249.atlassian.net/browse/KAN-1
**Code read for this stage:** `DashboardServer.java`, `ExecutionService.java`, `ExecutionServiceTest.java` and `DashboardServerTest.java` on `main`.

## Story
As a QA engineer I want to list the most recent test runs from the API so that I can see what has run without already knowing each run ID.

**Context:** GET /api/runs currently returns 405. Only POST is supported on /api/runs, and GET /api/runs/{id} returns a single run. ExecutionService keeps runs in an in-memory ConcurrentHashMap with no ordering or list accessor. The story is based on the decisions already confirmed in `stories/US-107.md`.

**Decisions:**
- GET /api/runs returns 200 with `{"runs":[<items>]}`, newest first. Each item has the same fields as GET /api/runs/{id}.
- At most 20 runs are returned by default. The optional query parameter `limit` accepts whole numbers 1 to 100.
- An invalid limit returns 400 with `{"error":"limit must be a whole number from 1 to 100."}`.
- With no runs yet, the response is 200 with `{"runs":[]}`.
- POST /api/runs keeps its current behavior. Other methods (e.g. PUT, DELETE) on /api/runs return 405 with the header `Allow: GET, POST`.
- Out of scope: filtering by status, pagination beyond limit, persistence across restarts, and any UI change.

## Functional requirements
- **FR1:** `GET /api/runs` returns HTTP 200 with the body `{"runs":[<items>]}`. Items are ordered newest first by start order. (AC1)
- **FR2:** Each item has exactly the fields that `GET /api/runs/{id}` returns. Those are `id`, `caseId`, `title`, `status`, `durationMs`, `timestamp` and `failureDetails`, as built by `jsonRun()`. (AC1)
- **FR3:** If no runs exist, the response is 200 with `{"runs":[]}`. (AC2)
- **FR4:** Without `limit`, at most 20 runs are returned. With a valid `limit=N`, at most N are returned. If fewer runs exist, all of them are returned. (AC3)
- **FR5:** A valid `limit` is a whole number from 1 to 100 written in decimal digits. (AC3, AC4)
- **FR6:** `limit=0`, `limit=101`, `limit=abc` and `limit=2.5` each return 400 with exactly `{"error":"limit must be a whole number from 1 to 100."}`. (AC4)
- **FR7:** `POST /api/runs` is unchanged. It still returns 202 with the run JSON, 400 for invalid input, and 413 for a body over 4096 bytes. (AC5)
- **FR8:** `PUT` and `DELETE` on `/api/runs` return 405 with the header `Allow: GET, POST`. (AC5)
- **FR9:** `GET /api/runs/{id}` and `/api/health` behave as they do now. Static files and the 404 handling also stay unchanged. (AC5)
- **FR10:** Tests cover the following (AC6):
  - ordering;
  - the default limit and a custom limit;
  - each invalid limit (0, 101, abc, 2.5);
  - the empty list;
  - the 405 case.
- **FR11:** README documents `GET /api/runs`, including the `limit` parameter, the error response and an example response. (AC7)

## Non-functional requirements
- **NFR1, no new dependencies:** The project has no runtime dependencies, and JSON is built by hand with `jsonRun()`, `jsonError()` and `quote()`. KAN-1 must keep that approach and add no library.
- **NFR2, deterministic ordering:** `Instant.now()` can tie for runs started in the same instant, and the UUID keys have no order. Newest-first must therefore not depend on the timestamp alone. It needs a monotonic start order, such as a sequence number or an insertion-ordered structure.
- **NFR3, thread safety:** The server uses 8 handler threads. Listing runs while other runs start must not throw, return duplicates, or return a half-built run. The existing `ConcurrentMap` and the `volatile` completion field must remain safe.
- **NFR4, bounded response:** The response holds at most 100 items, which bounds its size.
- **NFR5, input safety:**
  - Any `limit` value that is not valid, including very large numbers that overflow `int`, must produce the specified 400. It must never produce a 500 or an uncaught `NumberFormatException`.
  - Parsing must be strict and use no locale-dependent behavior.
  - The error message must be a fixed string with no reflected user input.
- **NFR6, response headers:** The new responses reuse `sendJson`. They carry `Content-Type: application/json; charset=utf-8`, `Cache-Control: no-store`, `X-Content-Type-Options: nosniff` and the existing Content-Security-Policy.
- **NFR7, compatibility:** Java 17 and Maven, with JUnit Jupiter 5.11.4 only. Tests must be fast and reliable. They should use the existing short `Duration` and port-0 server patterns and avoid long sleeps.
- **NFR8, code conventions:** Follow the existing style in `DashboardServer` and `ExecutionService`. Reuse the central `IllegalArgumentException` to 400 mapping in `handle()` where it fits.
- **NFR9, docs:** Add a CHANGELOG entry. The repo's CHANGELOG convention is a per-story entry, and so far it only has US-102.

## Assumptions
- **A1:** "Run" means any run in the in-memory store, including runs still In Progress. The story does not exclude them.
- **A2:** "Newest" means the order in which `start()` created the runs, not the order they completed in.
- **A3:** Each run's `status` and `durationMs` are computed when the list is built, as `Run.toResult()` does for single lookups.
- **A4:** The in-memory store stays unbounded and unpersisted. The story puts persistence out of scope.
- **A5:** The path is exactly `/api/runs`. `/api/runs/` with a trailing slash goes to `handleGetRun` with a blank id and keeps returning 404, as it does now.
- **A6:** The `limit` parameter is read only from the URL query string, and only on GET.
- **A7:** Where the story gives exact text, the exact text is the contract. That covers the error string and the `Allow: GET, POST` value, including the comma and the single space.
- **A8:** The front end (`static/app.js`, `index.html`) is untouched.

## Acceptance criteria
- **AC1:** `GET /api/runs` returns 200 and a `runs` array ordered newest first. Each item has the same fields as `GET /api/runs/{id}`.
- **AC2:** With no runs, `GET /api/runs` returns `{"runs":[]}`.
- **AC3:** Without `limit`, at most 20 runs are returned. With `limit=N`, at most N are returned.
- **AC4:** `limit=0`, `limit=101`, `limit=abc` and `limit=2.5` each return 400 with exactly `{"error":"limit must be a whole number from 1 to 100."}`.
- **AC5:** `POST /api/runs` still starts a run exactly as before. `PUT` or `DELETE` on `/api/runs` returns 405 with `Allow: GET, POST`.
- **AC6:** Unit tests in `ExecutionServiceTest` and `DashboardServerTest` cover ordering, the default and custom limit, each invalid limit, the empty list, and the 405 case.
- **AC7:** README documents `GET /api/runs` with an example response.

**Extra testable checks, derived from NFR5 and NFR2 and not new scope:**
- **T1:** A `limit` that overflows an `int`, such as `99999999999`, returns the AC4 400 and not a 500.
- **T2:** Runs started back to back in the same instant still come back in start order.

## Requirement to code trace
| Requirement | Likely location |
|---|---|
| FR1 to FR5, NFR2, NFR3 | A new list accessor with a limit in `ExecutionService`, plus a start-order marker on `Run` |
| FR5, FR6, NFR5 | `limit` parsing in `DashboardServer` |
| FR7, FR8 | Method branching in `DashboardServer` for `/api/runs`, replacing the POST-only `handleStartRun` check |
| FR8 | `sendMethodNotAllowed` sets `Allow` to the string it is given, but the message reads "Use the X method", so the two-method case needs a small change |
| FR10 | `ExecutionServiceTest`, `DashboardServerTest` |
| FR11, NFR9 | `README.md`, `CHANGELOG.md` |

## Open questions (human decision needed)
1. **Empty `limit` (`?limit=`):** Should it be a 400, or should it fall back to the default of 20? Suggested: 400, since the story says "whole numbers 1 to 100".
2. **Repeated `limit` (`?limit=5&limit=7`):** Should it be a 400, use the first value, or use the last? The story does not say.
3. **Other forms of whole numbers:** Should `+5`, `005`, ` 5` (with spaces) and `5 ` be accepted or rejected? Suggested: accept only plain digits. `-1` is rejected either way as out of range.
4. **Other methods:** Should `HEAD` and `OPTIONS` on `/api/runs` return 405 with `Allow: GET, POST`, or be handled differently? The story names only PUT and DELETE as examples, and today every non-POST method gets 405.
5. **405 message text:** The story fixes the `Allow` header but not the body. Is the message "Use the GET, POST method for this endpoint." acceptable, or should it be reworded, for example "Use GET or POST for this endpoint."?
6. **Query parameters on POST:** Should `POST /api/runs?limit=abc` ignore `limit` as it does now? Assumed yes.
7. **Unknown query parameters on GET** (for example `?foo=1`): Assumed ignored.
8. **Ordering of ties:** Start order is assumed to be the tiebreaker and `timestamp` stays the existing ISO-8601 `Instant` string. No new field (such as a sequence number) should appear in the JSON.

No files were changed in this stage. Maven and tests were not run.
