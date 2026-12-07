# KAN-1 – Code review

**Branch reviewed:** `story/kan-1-list-recent-runs`. Nothing was written to `main`, and `story/us-107` and `docs/add-us-107-story` were not opened.

**Result:** No correctness bugs were found and no fixes were made. There are no blockers and no high or medium issues. There are four low or info notes.

**Nothing was compiled or run.** Maven and tests could not be run. CI must run them on the pull request.

## How the branch was read
- The read, search and tree tools still return `main` content for these files. They cannot show the branch.
- Instead, `update_file_diff` was used with no-op instructions: replace a fragment with exactly itself, or change nothing if it already exists. The tool echoed the branch text for each fragment. Every echo showed identical before and after text.
- These parts were read on the branch this way:
  - **`ExecutionService.java`:** the imports, the `newestFirst` field, `start()` and `list()`.
  - **`DashboardServer.java`:**
    - the imports and constants;
    - the `/api/runs` routing block;
    - `handleRuns`, `handleListRuns`, `handleStartRun`, `parseLimit` and `jsonRunList`;
    - both `sendMethodNotAllowed` overloads.
  - **Both test classes:** the imports and every KAN-1 test and helper.
  - **Docs:** the README API section, the CHANGELOG KAN-1 section and the `architecture.md` API list.
- **Read only in part:** the rest of `DashboardServer` (`handle()`, `handleGetRun`, `serveStatic`) came from `main`, because it had no edits to show. The other `DashboardServerTest` tests were not seen, and `ExecutionServiceTest` showed only its imports and the six new tests.
- **No line numbers:** the tool returns no line numbers, so methods are cited instead of lines.
- **No file change intended:** these calls should not change any file. If they created empty commits, the PR assistant should check the diff.

## Findings

| # | Severity | Where | AC | Finding |
|---|---|---|---|---|
| R1 | Low | Process | all | CI has not run, so compile errors and test failures are still possible. None were found by reading. A person should check that the PR's `mvn verify` run is green before merge. |
| R2 | Low | Branches | n/a | `story/us-107` and `docs/add-us-107-story` still exist next to this branch. A person must confirm they hold no competing work before merge (design review F1). |
| R3 | Info | `DashboardServerTest` | AC4 | `005` (accepted) and `0000000005` (rejected, 10 characters) are untested. They are documented defaults for open question Q3. |
| R4 | Info | `ExecutionServiceTest` | AC1 | The optional concurrency test `listIsSafeDuringConcurrentStarts` was not written. The design review marked it optional, and the code relies on `ConcurrentLinkedDeque`'s documented behavior. |

## What was checked and found correct

**AC1, AC2, AC3 (ordering, empty list, limits):**
- `start()` does `runs.put` and then `newestFirst.addFirst(run)`.
- `list()` walks from the head, stops at `limit` items and returns `List.copyOf`.
- It throws `IllegalArgumentException` for `limit < 1`.
- Order comes from insertion, so ties in `Instant.now()` cannot reorder runs.
- `handleListRuns` returns 200 through `jsonRunList`.
  - It reuses `jsonRun`, so the fields and field order match `GET /api/runs/{id}`.
  - An empty list gives exactly `{"runs":[]}`.
- The default is 20 and the maximum is 100.

**AC4 (invalid limits):**
- `parseLimit` reads the raw query and matches the key `limit` literally.
- It rejects each of these:
  - a repeated `limit`;
  - a bare `limit`, which counts as an empty value;
  - an empty value;
  - a value longer than 9 characters (`99999999999`, so `Integer.parseInt` cannot overflow);
  - any non-ASCII-digit character, covering `abc`, `2.5`, `-1`, `+5` and `%2B5`;
  - a value outside 1 to 100.
- Every case throws `IllegalArgumentException(LIMIT_ERROR)`. The central catch in `handle()` turns it into 400 with exactly `{"error":"limit must be a whole number from 1 to 100."}`.
- No user input is reflected in the message.
- `/api/runs?` (empty query) and `?foo=1` fall back to the default of 20.

**AC5 (POST and other methods):**
- `handleRuns` sends GET to the list handler, POST to `handleStartRun` and everything else to a 405.
- The 405 sets `Allow: GET, POST` and uses the body "Use the GET or POST method for this endpoint."
- The POST body logic is unchanged, and only the method check was removed. `handle()` is the only caller, because the method is private.
- `POST /api/runs?limit=abc` ignores the query. Validation errors on POST still return 400 through the central catch.
- The old two-argument `sendMethodNotAllowed` delegates to the new overload with the same text, so health, run lookup and static 405s are unchanged.
- `/api/runs/` and `/api/runs/{id}` still go to `handleGetRun`.
- Responses go through `sendJson`, so the `Cache-Control: no-store`, `nosniff` and CSP headers apply.

**AC6 (tests):**
- `ExecutionServiceTest` has six new tests.
  - They cover the empty list, order, 50 back-to-back starts, limits, `list(0)` and `list(-1)`, and identity fields against `find`.
- `DashboardServerTest` has nine new tests.
  - They cover the empty body, order, parity with the single-run lookup, the default of 20 with `limit` 3, 1 and 100, every invalid limit, unknown parameters, PUT and DELETE returning 405, headers, and POST ignoring the query.
  - They seed runs directly through the `ExecutionService`.
  - The tests that check order and counts use 30-second run durations, so their runs stay In Progress.
  - The parity test polls up to about 2 seconds, so it should not flake.
- The `"id":` count helper cannot match `"caseId":`, because the `I` is uppercase and `"id":` needs a quote before it.
- The tests use no timing assertions beyond that polling loop.

**AC7 and docs:**
- The README section lists `id`, `caseId`, `title`, `status`, `durationMs`, `timestamp` and `failureDetails`, the same order as `jsonRun`.
- It also covers the default, the range, the 400 and 405 behavior, in-progress runs, in-memory storage and the missing authentication.
- The CHANGELOG entry and the one `architecture.md` bullet match the implemented behavior.
- The README and CHANGELOG fragments contain no placeholder dots.

**Not changed:** `pom.xml`, `ci.yml`, the static front end, `Run` and `RunResult`. No new field appears in the JSON.

## Fixes made
None. No files were changed on purpose.

## Left for humans
- Confirm the PR's CI run is green (R1).
- Resolve the duplicate US-107 branches (R2).
- Confirm the defaults from design review section 3 (Q1 to Q9). The most notable are the unauthenticated exposure of run IDs, case IDs and titles, and the 400 for an empty or repeated `limit`.
