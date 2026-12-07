# KAN-1 – Architecture

**Inputs:** Jira KAN-1, the approved requirements, and `stories/US-107.md`.

**Correction to stage 1:** The Java sources are in `src/main/java/org/example/dashboard/` and `src/test/java/org/example/dashboard/`, not `org/example/`.

No code was written in this stage and Maven was not run.

## 1. Components touched

| File | Class or member | Change |
|---|---|---|
| `src/main/java/org/example/dashboard/ExecutionService.java` | `ExecutionService` | Add a newest-first index of runs and a public `list(int limit)` method. `start()` also adds each run to the index. |
| `src/main/java/org/example/dashboard/DashboardServer.java` | `handle()`, `handleStartRun()`, `sendMethodNotAllowed()` | Route `/api/runs` through a new method dispatcher. Add a list handler, `limit` parsing, a list JSON builder and a two-method 405 response. |
| `src/test/java/org/example/dashboard/ExecutionServiceTest.java` | `ExecutionServiceTest` | Add tests for ordering, empty list, limit and tie order. |
| `src/test/java/org/example/dashboard/DashboardServerTest.java` | `DashboardServerTest` | Add HTTP tests for the list, `limit` handling and 405. |
| `README.md` | New "API" section | Document `GET /api/runs`. |
| `CHANGELOG.md` | New entry | Add a KAN-1 (US-107) entry. |
| `architecture.md` | `## API` section | Add a `GET /api/runs` bullet. |

**Not touched:**
- `ExecutionService.Run` (the private inner class) and the `RunResult` record are unchanged. No new field appears in the JSON.
- `pom.xml`, the static front end (`app.js`, `index.html`, `styles.css`) and CI are unchanged.

## 2. Design

### 2.1 Ordering and storage (`ExecutionService`)
- Keep `ConcurrentMap<String, Run> runs` for `find(id)`.
- Add `ConcurrentLinkedDeque<Run> newestFirst`.
- In `start()`, after validation:
  1. `runs.put(id, run)`
  2. `newestFirst.addFirst(run)`
  3. schedule completion
  4. `return run.toResult()`
- The deque head is always the most recently added run. Order therefore comes from insertion, not from `Instant.now()` or the random UUID. This covers NFR2 and T2 without a sequence counter and without changing `Run`.
- A run is in the deque before `start()` returns. A client that has the `start()` response can therefore see that run in the next list call.
- `list(int limit)` walks the deque from the head and stops after `limit` items. Each item is built with `run.toResult()`. The cost is O(limit), not O(total runs).
- `list` throws `IllegalArgumentException` if `limit < 1`. This is a defensive guard for direct callers. The HTTP limit contract belongs to the server.
- `list` returns an immutable `List<RunResult>`, which is empty when there are no runs.
- Thread safety: `ConcurrentLinkedDeque` iteration is weakly consistent. It does not throw `ConcurrentModificationException`, and it does not return an item twice. `toResult()` reads the `volatile completedAtNanos` once, so status and duration come from one read.

**Alternatives rejected:**
- Sorting `runs.values()` by timestamp. Ties break it, and it is O(n log n) on an unbounded store.
- An `AtomicLong` sequence stored on `Run`. It works, but it adds a field and a sort, and the deque gives the same order for free. A `ConcurrentSkipListMap<Long, Run>` is the fallback if the design review wants explicit sequence numbers.

### 2.2 Routing and methods (`DashboardServer`)
- In `handle()`, `/api/runs` now calls a new `handleRuns(exchange)`.
- `handleRuns` dispatches on the request method:
  - `GET` calls `handleListRuns`.
  - `POST` calls the existing `handleStartRun` body. The method check at its top is removed because the dispatcher has already done it. The remaining body is unchanged, so FR7 and AC5 hold.
  - Any other method returns 405 with `Allow: GET, POST`.
- `exchange.getRequestURI().getPath()` excludes the query string. `/api/runs?limit=5` therefore still matches the `/api/runs` branch.
- `/api/runs/` (trailing slash) and `/api/runs/{id}` still go to `handleGetRun`. They are unchanged (A5).
- `sendMethodNotAllowed(exchange, expected)` currently writes `"Use the " + expected + " method"`. For two methods that reads badly.
  - Add an overload that takes the `Allow` value and a message.
  - The existing one-method callers (health, run lookup, static files) keep their current text through the old method.
  - The new call uses `Allow: GET, POST` and the body `Use the GET or POST method for this endpoint.` The story fixes only the header, so the body text is open (Q5).
- Using the 405 rule for all non-GET and non-POST methods means HEAD and OPTIONS on `/api/runs` also get 405 with `Allow: GET, POST` (Q4). This matches today's behavior, where every non-POST method gets 405.

### 2.3 `limit` parsing (`DashboardServer`)
- Constants: `DEFAULT_RUN_LIMIT = 20` and `MAX_RUN_LIMIT = 100`.
- Source: `exchange.getRequestURI().getRawQuery()`. If it is null or has no `limit` parameter, use 20.
- The query is split on `&`, and each pair on the first `=`. Only a parameter whose key is `limit` is read. Other parameters are ignored (Q7). A pair whose key cannot be decoded is also ignored. This stops a bad `%` sequence in an unrelated key from becoming a 400.
- The value is accepted only if all of these hold:
  - It is non-empty.
  - Every character is `'0'` to `'9'`. Use an explicit character comparison, not `Character.isDigit`, which accepts non-ASCII digits.
  - It has at most 9 characters, so `Integer.parseInt` cannot overflow.
  - Its integer value is from 1 to 100.
- Anything else throws `new IllegalArgumentException("limit must be a whole number from 1 to 100.")`. The existing `catch (IllegalArgumentException)` in `handle()` turns it into 400 with `jsonError(message)`. The body is exactly `{"error":"limit must be a whole number from 1 to 100."}`.
- A value that fails URL decoding (for example `limit=%zz`) is caught inside the parser and rethrown as the same fixed message. Without this catch, `URLDecoder`'s own message would be returned.
- The message is a constant. No user input is echoed back (NFR5).
- The cases `limit=0`, `101`, `abc`, `2.5`, `99999999999` (T1), `-1`, `+5`, an empty value and a value with spaces all fail the rules above, so they return 400.
- Repeated `limit` (`?limit=5&limit=7`) is rejected with the same 400. It is ambiguous, and strictness is safest (Q2).
- Leading zeros are accepted up to 9 characters. For example `005` is read as 5 and `0000000005` (10 characters) is rejected. See Q3.
- `limit` is read only on GET (A6). `POST /api/runs?limit=abc` ignores the query, as it does today (Q6).

(The design review later simplified the parsing: the raw value is validated without decoding. See `design-review.md`.)

### 2.4 Response (`DashboardServer`)
- Add `jsonRunList(List<RunResult>)`. It returns `{"runs":[` followed by the `jsonRun` outputs joined by commas, then `]}`.
- Reusing `jsonRun` guarantees the same fields and field order as `GET /api/runs/{id}` (FR2).
- The empty list gives `{"runs":[]}`.
- The response is sent with `sendJson(exchange, 200, body)`. It carries `Content-Type`, `Cache-Control: no-store`, `X-Content-Type-Options: nosniff` and the existing CSP (NFR6).

### 2.5 Data flow
```mermaid
flowchart LR
    Client[HTTP client] -->|GET /api/runs?limit=N| Handle[DashboardServer.handle]
    Handle --> Runs[handleRuns: dispatch by method]
    Runs -->|GET| Parse[parse limit: default 20, 1 to 100]
    Parse -->|invalid| Err[IllegalArgumentException then 400 with fixed message]
    Parse -->|valid| List[ExecutionService.list limit]
    List -->|newest first| Deque[ConcurrentLinkedDeque of Run]
    List --> Json[jsonRunList using jsonRun]
    Json --> Send[sendJson 200]
    Runs -->|POST| Start[handleStartRun then ExecutionService.start]
    Start --> Map[runs map and deque addFirst]
    Runs -->|other| M405[405 and Allow: GET, POST]
```

## 3. Acceptance criteria mapping

| AC | Design element | Verification |
|---|---|---|
| AC1: 200, `runs` array, newest first, same fields | `ExecutionService.list` walks the deque from the head. `handleListRuns` uses `jsonRunList` and `jsonRun`. | `DashboardServerTest`: start 3 runs, GET, check the order of titles or ids and that all 7 fields are present. `ExecutionServiceTest`: `list` returns the reverse of the start order. |
| AC2: empty list | `list` returns an empty list and `jsonRunList` renders `{"runs":[]}`. | Both test classes, on a fresh service and server. The HTTP body is asserted exactly. |
| AC3: default 20 and custom limit | The default constant applies when no `limit` is given. `list(limit)` stops after N items. | Start 25 runs and check that exactly 20 are returned. Then `limit=3` returns 3, and `limit=100` with 25 runs returns 25. |
| AC4: four invalid limits return the exact 400 | `limit` parsing in 2.3. It throws `IllegalArgumentException`, and `handle()` maps it to 400. | Test `0`, `101`, `abc`, `2.5` and assert the exact body and status. Also test T1 (`99999999999`) and an empty value. |
| AC5: POST unchanged, PUT/DELETE give 405 with `Allow: GET, POST` | `handleRuns` dispatches POST to the unchanged start logic. All other methods go to the two-method 405. | The existing `startsAndPollsRunAndRejectsBadRequests` test must still pass unchanged. A new test sends PUT and DELETE and asserts status 405 and `Allow` equal to `GET, POST`. |
| AC6: tests | Test additions are listed in section 6. | Both classes cover ordering, default and custom limit, each invalid limit, the empty list and the 405 case. |
| AC7: README | New "API" section in `README.md`. | Review of the file in the code review stage. |

**NFRs and checks not covered by an AC:**

| Item | Design element |
|---|---|
| NFR1, no new dependencies | Hand-built JSON and JDK classes only. `pom.xml` is unchanged. |
| NFR2 and T2, tie-safe order | The deque insertion order replaces the timestamp. A test starts runs back to back with no sleeps and expects the reverse start order. |
| NFR3, thread safety | Concurrent collections only, with no shared mutable state added. |
| NFR4, bounded response | The server caps `limit` at 100. |
| NFR5 and T1, input safety | Parsing rules in 2.3. The 9-character cap prevents overflow. Nothing is reflected. |
| NFR9 | `CHANGELOG.md` entry. |

## 4. Security considerations
- **Information exposure (new).** Today, reading a run needs its random UUID, which acts as an unguessable handle. `GET /api/runs` lets any client list the latest 100 runs, including their IDs, case IDs and titles.
  - The server binds a wildcard address (`new InetSocketAddress(port)`) and has no authentication. The README states that the login is only a demo gate.
  - The story asks for this behavior, so the design is not changed for it. A human should accept this change in exposure explicitly (see Q9).
- **Input handling.** `limit` is strictly validated with a fixed error text, so there is no reflection, no overflow and no 500 path. The result size is bounded, so one request cannot return an unbounded body.
- **Headers.** The new responses go through `sendJson`, so they get the same `nosniff`, `no-store` and CSP headers as the other endpoints.
- **No new surface.** There is no new write path, no file access and no outbound call.

## 5. Risks

| # | Risk | Impact | Mitigation |
|---|---|---|---|
| R1 | The run store is unbounded (existing). Listing is cheap, but memory still grows with every `POST`. | Low for a demo. Out of scope (A4). | Noted only. |
| R2 | The deque order is the order of `addFirst`, not the order of `Instant.now()`. Two simultaneous starts could swap their timestamps and their list positions. | Cosmetic, because the story does not promise timestamp order. | Documented as A2. The `timestamp` field stays unchanged. |
| R3 | In-progress runs appear in the list (A1), and their `durationMs` changes between calls. | Expected for a live view. | Mention it in the README example. |
| R4 | `sendMethodNotAllowed` changes could affect health, run lookup and static 405 tests. | Low. | Keep the old method and its text. Add a new overload instead of editing it. |
| R5 | Removing the method check from `handleStartRun` could expose it to a wrong method if it is called from elsewhere. | Low. `handle()` is its only caller. | The code review should confirm that no other call exists. |
| R6 | HEAD on `/api/runs` now returns a 405 with a body. How the JDK `HttpServer` treats a body on HEAD was not verified. | Low. The existing endpoints already behave this way for non-GET methods. | Do not add a HEAD test unless verified. |
| R7 | Strict parsing decisions (Q1 to Q3) may differ from what the story owner wants. | Low. Each is a one-line rule. | Confirm before implementation. |

## 6. Test design (no code written in this stage)

**`ExecutionServiceTest`** (use `Duration.ZERO` or short durations, with no long sleeps):
- `list` on a new service returns an empty list.
- Start 3 runs and check that `list(10)` returns them newest first.
- Start 50 runs in a tight loop (a tie test). `list(50)` must be the exact reverse of the start order, matched by id.
- `list(2)` returns only the 2 newest.
- `list(0)` and `list(-1)` throw `IllegalArgumentException`.
- Each item matches `find(id)` in its identity fields (`id`, `caseId`, `title`).

**`DashboardServerTest`** (port 0, the existing `get` helper, plus a small helper for other methods):
- An empty `GET /api/runs` returns 200 and exactly `{"runs":[]}`.
- Ordering: start runs via the `ExecutionService` instance passed to the server, then check the title order in the body.
- Default limit: 25 runs give 20 items. Count the `"id":` occurrences or parse the body minimally.
- Custom limit: `limit=3` returns 3. `limit=100` is accepted.
- Invalid values `0`, `101`, `abc`, `2.5`, `99999999999`, an empty value and `-1`: each returns 400 with the exact error body.
- An unknown parameter (`?foo=1`) is ignored.
- PUT and DELETE return 405, and `Allow` equals `GET, POST`.
- Response headers on the list: `Content-Type` is JSON and `Cache-Control` is `no-store`.
- Regression: `startsAndPollsRunAndRejectsBadRequests`, `servesDashboardAndHealthEndpoint` and `returnsNotFoundForUnknownStaticPath` remain unchanged.

CI runs these tests on the pull request. They cannot be run in this environment.

## 7. Assumptions carried from the requirements
A1 to A8 stand as written in the requirements. The architecture adds one decision: the order comes from deque insertion order. The story's wording, "newest first", stays satisfied.

## 8. Open questions
No answers came back for the requirements questions. The design takes a default for each question so work can continue.

1. **Q1, empty `limit` (`?limit=`):** The design returns 400. Confirm, or choose the default of 20 instead.
2. **Q2, repeated `limit`:** The design returns 400. Confirm, or choose "first wins" or "last wins".
3. **Q3, number forms:** The design accepts ASCII digits only, up to 9 characters, so `005` is accepted and `+5`, ` 5` and `5 ` are rejected. Confirm.
4. **Q4, HEAD and OPTIONS on `/api/runs`:** The design returns 405 with `Allow: GET, POST`. Confirm.
5. **Q5, 405 body text:** The design uses "Use the GET or POST method for this endpoint." Confirm or reword.
6. **Q6, query on POST:** `limit` is ignored on POST. Confirm.
7. **Q7, unknown query parameters on GET:** They are ignored. Confirm.
8. **Q8, no new JSON field:** The design adds no sequence field. Confirm.
9. **Q9, exposure of run IDs:** Listing makes run IDs, case IDs and titles readable by anyone who can reach the port, and the server has no authentication. Confirm that this is acceptable for the demo.
