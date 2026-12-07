# KAN-1 – Design review and plan

**Inputs:** the architecture, Jira KAN-1 and `stories/US-107.md`.

**Files re-read on `main`:**
- `DashboardServer.java` and `ExecutionService.java`
- `DashboardServerTest.java` and `ExecutionServiceTest.java`
- `README.md`, `CHANGELOG.md`, `architecture.md`, `pom.xml` and `ci.yml`

No code was written and no files were changed in this stage. Maven was not run.

**Verdict:** The architecture is sound and every AC maps to a design element. There are **no blockers**. Three refinements are recommended (F2, F3 and F4 below). Everything else is accepted.

## 1. Findings, ranked

| # | Severity | Finding | Decision |
|---|---|---|---|
| F1 | Medium | The repo already has the branches `story/us-107` and `docs/add-us-107-story`. They were not opened, because writing is allowed only on the KAN-1 story branch. If someone has already started US-107 there, the two branches will conflict in `DashboardServer.java`, `ExecutionService.java` and the tests. | Work on `story/kan-1-list-recent-runs`, as the rules require. This is **not a blocker**. A human should check that `story/us-107` holds no competing work and should retire one of the two branches before merge. |
| F2 | Medium | The architecture `limit` parsing is more complex than it needs to be. It splits the query, decodes keys and values, ignores keys that fail to decode, and catches decode errors to hide the `URLDecoder` message. Each of those steps is a possible bug and needs its own test. | **Simplify.** Split the raw query on `&` and on the first `=`. Match the key `limit` literally on the raw text. Validate the raw value without decoding it. A percent-encoded value such as `%35` is therefore rejected, and a percent-encoded key such as `%6Cimit` is treated as an unknown parameter. This removes the decode-failure path and the leak risk. A bare `?limit` with no `=` counts as an empty value and returns 400. |
| F3 | Medium | The test plan has a flakiness risk. Fixed sleeps are fragile. Comparing a list item with `GET /api/runs/{id}` is only exact once the run is complete, because `durationMs` of an in-progress run changes between calls. | **Seed runs directly through the `ExecutionService` instance** that the test passes to the server. Do not seed 25 runs over HTTP. Use a long run duration for tests that only check order and counts, and assert nothing about status in them. For the field-parity test, poll until the status is no longer "In Progress" (up to 2 seconds) and then compare the exact bodies. Do not add HEAD or OPTIONS tests (F7). |
| F4 | Medium | Maven cannot be run in this workflow. `update_file_diff` applies a written description of the change, not a patch, so a compile error (a missing import or a typo) would only show up in CI. | After each file write, re-read the file from the branch. Check imports, braces and unused imports by eye. Keep edits small, with one task per file. The implementation stage must say plainly that nothing was compiled or run. |
| F5 | Low | The requirements open questions Q1 to Q9 are unanswered. The architecture took a default for each. | **Adopt the defaults.** They are listed in section 3. None blocks work, and each can be reversed in about one line plus one test. They stay open for the human at the PR. |
| F6 | Low | "Newest first" means insertion order in the deque. The `timestamp` field comes from `Instant.now()` before the insert. Two simultaneous starts could therefore appear in an order that differs from their timestamps by microseconds. | **Accept.** State "newest first means most recently started, by server insertion order" in the README. Add no sequence field to the JSON (Q8). |
| F7 | Low | HEAD on `/api/runs` would now get a 405 with a body. How the JDK `HttpServer` handles a body on HEAD was not verified. The existing endpoints already behave this way for non-GET methods. | **Accept.** Return 405 with `Allow: GET, POST` for every method other than GET and POST. Do not write a HEAD or OPTIONS test, because it cannot be verified here. |
| F8 | Low | Listing exposes run IDs, case IDs and titles to anyone who can reach the port. The server has no authentication (Q9). | **Accept.** The story asks for this. Do not add auth. Add one sentence to the README noting that the endpoint is unauthenticated, in line with its existing demo-login warning. |
| F9 | Low | The deque is a second, unbounded reference list next to the map. It adds only a pointer per run. | **Accept.** Never call `size()` on the deque, because it is O(n). `list` must stop after `limit` items. |
| F10 | Info | Architecture R5 (a wrong method reaching `handleStartRun`) is not a real risk. `handleStartRun` is private and `handle()` is its only caller. | Downgraded. Remove the method check from `handleStartRun` and let `handleRuns` dispatch. |
| F11 | Info | `architecture.md` is long and has several per-story sections. A broad edit risks damaging it. | Make exactly one change, which is to add one bullet to the `## API` list. Leave the top diagram alone. Add no KAN-1 section. |

**Checked and found acceptable:**
- `ConcurrentLinkedDeque.addFirst` with head-first iteration gives a stable order, with no duplicates and no `ConcurrentModificationException`.
- `toResult()` reads the `volatile completedAtNanos` once per call.
- The central `catch (IllegalArgumentException)` in `handle()` already produces the 400 and the `{"error":<message>}` body, so a parse error only needs to throw it.
- The 405 overload leaves the existing one-method callers untouched.
- `getRequestURI().getPath()` excludes the query string, so `/api/runs?limit=5` still routes correctly.
- The existing test `startsAndPollsRunAndRejectsBadRequests` stays valid, because the POST body logic is unchanged.
- `pom.xml` and `ci.yml` need no change. CI runs `mvn --batch-mode verify`.

## 2. Final design decisions

| ID | Decision |
|---|---|
| D1 | `ExecutionService` gets a private `ConcurrentLinkedDeque<Run> newestFirst`. `start()` calls `runs.put`, then `newestFirst.addFirst(run)`, then schedules completion. `Run` and `RunResult` are unchanged. |
| D2 | `public List<RunResult> list(int limit)`. It throws `IllegalArgumentException` if `limit < 1`. It returns an immutable list that stops after `limit` items and is empty when there are no runs. |
| D3 | `handle()` sends `/api/runs` to a new `handleRuns`. GET goes to a list handler. POST goes to the unchanged start logic. Every other method gets 405 with `Allow: GET, POST`. The body text is "Use the GET or POST method for this endpoint." |
| D4 | The `sendMethodNotAllowed(exchange, expected)` method keeps its current behavior. Add an overload that takes the `Allow` value and the message, and have the old method delegate to it. |
| D5 | Constants: `DEFAULT_RUN_LIMIT = 20` and `MAX_RUN_LIMIT = 100`. Parsing follows F2. The value must be non-empty and ASCII digits only. It may have at most 9 characters, and its value must be 1 to 100. A repeated `limit` is rejected. Anything else throws `IllegalArgumentException("limit must be a whole number from 1 to 100.")`. |
| D6 | `jsonRunList` returns `{"runs":[` plus the `jsonRun` outputs joined by commas, then `]}`. The field set therefore always matches the single-run lookup. `sendJson` supplies the headers. |
| D7 | `limit` is read on GET only. POST ignores the query string. Unknown parameters on GET are ignored. |
| D8 | Docs: a new "API" section in the README, a KAN-1 entry in `CHANGELOG.md`, and one bullet in `architecture.md`. |

## 3. Assumptions adopted (confirm at the PR, none blocking)

| Q | Default adopted |
|---|---|
| Q1 | `?limit=` and a bare `?limit` return 400. |
| Q2 | A repeated `limit` returns 400. |
| Q3 | Plain ASCII digits only, up to 9 characters. `005` is accepted. `+5`, ` 5`, `5 `, `-1` and `%35` are rejected. |
| Q4 | HEAD and OPTIONS return 405 with `Allow: GET, POST`. |
| Q5 | The 405 body is "Use the GET or POST method for this endpoint." |
| Q6 | `POST /api/runs?limit=abc` still returns 202. |
| Q7 | Unknown query parameters on GET are ignored. |
| Q8 | There is no new JSON field. |
| Q9 | The unauthenticated exposure is accepted, as the story requests. |

## 4. Task list (dependency-ordered)

**Blockers: none.**

### T0 – Create the story branch
- **Files:** none.
- **Depends on:** nothing.
- **Steps:**
  - Call `list_branches_in_repo` and check for `story/kan-1-list-recent-runs`.
  - If it is missing, create `story/kan-1-list-recent-runs` from `main`.
  - Call `set_active_branch` before any write.
- **Check:** the first read-back shows the branch is active. Note F1 in the implementation report.

### T1 – `ExecutionService.list` and the ordering index
- **Files:** `src/main/java/org/example/dashboard/ExecutionService.java`
- **Depends on:** T0.
- **Covers:** AC1, AC2, AC3 (service part), NFR2, NFR3.
- **Change:** D1 and D2. Add the imports `java.util.ArrayList`, `java.util.Collections` (or `List.copyOf`), `java.util.List` and `java.util.concurrent.ConcurrentLinkedDeque`.
- **Test approach:** T2 covers it. Re-read the file afterwards (F4).

### T2 – `ExecutionServiceTest` additions
- **Files:** `src/test/java/org/example/dashboard/ExecutionServiceTest.java`
- **Depends on:** T1. T2 may be written in parallel with T1 and then checked against it.
- **Covers:** AC1, AC2, AC3, AC6, T2 (tie order).
- **Tests to add** (JUnit 5, the existing `try (ExecutionService ...)` style, no long sleeps):
  - `listIsEmptyForNewService`.
  - `listReturnsNewestFirst`: start 3 runs and check that the ids come back in reverse start order.
  - `listKeepsStartOrderForRunsStartedBackToBack`: start 50 runs in a tight loop. `list(50)` must match the reversed id list exactly.
  - `listHonoursLimit`: `list(2)` returns only the 2 newest runs. A limit larger than the run count returns all runs.
  - `listRejectsNonPositiveLimit`: `list(0)` and `list(-1)` throw `IllegalArgumentException`.
  - `listItemsMatchFind`: each listed `id`, `caseId` and `title` equals the `find(id)` result.
  - Optional, as a P3: `listIsSafeDuringConcurrentStarts`. Four threads start runs while the main thread calls `list(100)` in a loop. Assert that no exception occurs and that each list has unique ids. Assert no timing.

### T3 – `DashboardServer` routing, `limit` parsing, list JSON and 405
- **Files:** `src/main/java/org/example/dashboard/DashboardServer.java`
- **Depends on:** T1.
- **Covers:** AC1 to AC5, NFR5, NFR6.
- **Change:** D3 to D7.
  - Add `import java.util.List;`.
  - Remove the method check from `handleStartRun`.
  - Leave the other handlers and the static map unchanged.
- **Test approach:** T4 covers it. Re-read the file afterwards (F4).

### T4 – `DashboardServerTest` additions
- **Files:** `src/test/java/org/example/dashboard/DashboardServerTest.java`
- **Depends on:** T1 and T3.
- **Covers:** AC1 to AC6 and the extra checks T1 (overflow) and T2 (tie order).
- **Approach:** Seed runs through the `ExecutionService` that the test passes to the server (F3). Add a small helper that sends PUT and DELETE with `HttpRequest.BodyPublishers.noBody()`. Add an occurrence-count helper for `"id":`.
- **Tests to add:**
  - `listsNoRunsAsEmptyArray`: 200 and exactly `{"runs":[]}`.
  - `listsRunsNewestFirst`: start runs titled "Run 1" to "Run 3" and check that the titles appear in the order 3, 2, 1.
  - `listItemMatchesSingleRunLookup`: start one run with a short duration. Poll until the status is not "In Progress", up to 2 seconds. Then the list body must equal `{"runs":[` plus the `GET /api/runs/{id}` body plus `]}`.
  - `listDefaultsToTwentyAndHonoursLimit`: seed 25 runs.
    - The default call returns 20.
    - `limit=3` returns 3.
    - `limit=1` returns only the newest run.
    - `limit=100` returns 25.
  - `listRejectsInvalidLimits`: loop over `0`, `101`, `abc`, `2.5`, `99999999999`, `-1`, `+5` and the empty value `limit=`. Also cover the bare `?limit` and `?limit=5&limit=7`. Each must return 400 with exactly `{"error":"limit must be a whole number from 1 to 100."}`.
  - `listIgnoresUnknownQueryParameters`: `?foo=1` returns 200, and `?foo=1&limit=2` returns 2 items.
  - `runsEndpointRejectsOtherMethods`: PUT and DELETE return 405 with `Allow` equal to `GET, POST`.
  - `listSendsJsonAndNoStoreHeaders`: `Content-Type` starts with `application/json` and `Cache-Control` is `no-store`.
  - `postIgnoresLimitQuery`: `POST /api/runs?limit=abc` with a valid form body returns 202.
- **Regression:** the three existing tests stay unchanged.

### T5 – Documentation
- **Files:** `README.md`, `CHANGELOG.md`, `architecture.md`
- **Depends on:** T3, so the text matches the real behavior.
- **Covers:** AC7, NFR9.
- **Changes:**
  - **`README.md`:** add an "API" section.
    - Document `GET /api/runs` with the default of 20 and the `limit` range of 1 to 100.
    - Show a 400 example and a 405 example with `Allow: GET, POST`.
    - Include an example response with the real field order: `id`, `caseId`, `title`, `status`, `durationMs`, `timestamp`, `failureDetails`.
    - State that newest first means most recently started.
    - State that runs are in memory only and reset on restart.
    - State that in-progress runs appear and their `durationMs` changes between calls.
    - State that the endpoint is unauthenticated.
    - Do not change the other README sections.
  - **`CHANGELOG.md`:** add a "KAN-1 / US-107" entry above or below the US-102 entry, in the same bullet style.
  - **`architecture.md`:** add one bullet to the `## API` list for `GET /api/runs`. Change nothing else (F11).
- **Test approach:** Read each file back after writing it. In the code review stage, compare the README example with `jsonRun` field by field.

## 5. Dependency order and traceability

```
T0 -> T1 -> T3 -> T4
       |      \-> T5
       \-> T2   (T2 can be written alongside T1)
```

| AC | Tasks | Verified by |
|---|---|---|
| AC1 | T1, T3 | T2 ordering tests, T4 `listsRunsNewestFirst` and `listItemMatchesSingleRunLookup` |
| AC2 | T1, T3 | T2 `listIsEmptyForNewService`, T4 `listsNoRunsAsEmptyArray` |
| AC3 | T1, T3 | T2 `listHonoursLimit`, T4 `listDefaultsToTwentyAndHonoursLimit` |
| AC4 | T3 | T4 `listRejectsInvalidLimits` |
| AC5 | T3 | The unchanged existing POST test, `postIgnoresLimitQuery`, `runsEndpointRejectsOtherMethods` |
| AC6 | T2, T4 | The test lists above |
| AC7 | T5 | Read-back and the code review stage |

## 6. Constraints for the implementation stage
- Write only to `story/kan-1-list-recent-runs`, and never to `main`.
- Do not change `pom.xml`, `ci.yml`, the static front end, `Run` or `RunResult`.
- The environment cannot run Maven. The implementation stage must say that plainly, report the tests as written but not run, and leave the run to CI on the pull request.
- Before the PR, a human should check the following:
  - F1, the existing `story/us-107` branch.
  - The adopted defaults in section 3.
