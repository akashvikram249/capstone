package org.example.dashboard;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DashboardServerTest {
    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void servesDashboardAndHealthEndpoint() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ofMillis(20));
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();

            HttpResponse<String> page = get(server, "/");
            HttpResponse<String> health = get(server, "/api/health");

            assertEquals(200, page.statusCode());
            assertTrue(page.body().contains("Caseflow"));
            assertTrue(page.headers().firstValue("Content-Security-Policy").orElse("").contains("default-src 'self'"));
            assertEquals(200, health.statusCode());
            assertEquals("{\"status\":\"ok\"}", health.body());
        }
    }

    @Test
    void startsAndPollsRunAndRejectsBadRequests() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ofMillis(40));
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();
            URI base = URI.create("http://localhost:" + server.port());

            HttpResponse<String> started = client.send(
                    HttpRequest.newBuilder(base.resolve("/api/runs"))
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            .POST(HttpRequest.BodyPublishers.ofString("caseId=TC-9&title=Saved+case&outcome=fail"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());

            assertEquals(202, started.statusCode());
            assertTrue(started.body().contains("\"status\":\"In Progress\""));
            String id = started.body().split("\"id\":\"")[1].split("\"")[0];

            Thread.sleep(100);
            HttpResponse<String> completed = get(server, "/api/runs/" + id);
            assertEquals(200, completed.statusCode());
            assertTrue(completed.body().contains("\"status\":\"Failed\""));
            assertTrue(completed.body().contains("Simulated UI assertion failed"));

            HttpResponse<String> invalid = client.send(
                    HttpRequest.newBuilder(base.resolve("/api/runs"))
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            .POST(HttpRequest.BodyPublishers.ofString("caseId=TC-9&title=Saved+case&outcome=other"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(400, invalid.statusCode());
            assertTrue(invalid.body().contains("\"error\""));

            HttpResponse<String> missing = get(server, "/api/runs/missing");
            assertEquals(404, missing.statusCode());
            assertFalse(missing.body().isBlank());
        }
    }

    @Test
    void returnsNotFoundForUnknownStaticPath() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ZERO);
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();
            HttpResponse<String> response = get(server, "/not-a-page");

            assertEquals(404, response.statusCode());
            assertTrue(response.body().contains("Not found"));
        }
    }

    // US-107: GET /api/runs tests.

    private static final String LIMIT_ERROR_BODY = "{\"error\":\"limit must be a whole number from 1 to 100.\"}";
    private static final String METHOD_ERROR_BODY = "{\"error\":\"Use the GET, POST method for this endpoint.\"}";
    private static final Instant BASE = Instant.parse("2024-01-01T00:00:00Z");

    private static int count(String text, String needle) {
        int found = 0;
        int from = 0;
        while ((from = text.indexOf(needle, from)) >= 0) {
            found++;
            from += needle.length();
        }
        return found;
    }

    private HttpResponse<String> request(DashboardServer server, String method, String pathAndQuery)
            throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + server.port() + pathAndQuery))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> postRun(DashboardServer server, String pathAndQuery, String form)
            throws Exception {
        return client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + server.port() + pathAndQuery))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(form))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static void startRuns(ExecutionService execution, int total) {
        for (int index = 1; index <= total; index++) {
            execution.start("TC-" + index, "Case " + index, "pass");
        }
    }

    @Test
    void listsRunsNewestFirstWithJsonHeaders() throws Exception {
        Clock clock = new ExecutionServiceTest.PresetClock(BASE, BASE.plusSeconds(1), BASE.plusSeconds(2));
        try (ExecutionService execution = new ExecutionService(Duration.ofMinutes(5), clock);
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();
            startRuns(execution, 3);

            HttpResponse<String> response = get(server, "/api/runs");

            assertEquals(200, response.statusCode());
            assertEquals("application/json; charset=utf-8",
                    response.headers().firstValue("Content-Type").orElse(""));
            assertEquals("no-store", response.headers().firstValue("Cache-Control").orElse(""));
            assertTrue(response.body().startsWith("{\"runs\":[{\"id\":\""));
            assertTrue(response.body().endsWith("}]}"));
            assertEquals(3, count(response.body(), "\"caseId\":"));
            int first = response.body().indexOf("\"caseId\":\"TC-3\"");
            int second = response.body().indexOf("\"caseId\":\"TC-2\"");
            int third = response.body().indexOf("\"caseId\":\"TC-1\"");
            assertTrue(first >= 0 && first < second && second < third);
            for (String field : List.of("\"id\":", "\"caseId\":", "\"title\":", "\"status\":",
                    "\"durationMs\":", "\"timestamp\":", "\"failureDetails\":")) {
                assertEquals(3, count(response.body(), field));
            }
            assertFalse(response.body().toLowerCase().contains("sequence"));
        }
    }

    @Test
    void listsEmptyRunsArrayWhenNoRunsExist() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ZERO);
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();

            HttpResponse<String> response = get(server, "/api/runs");

            assertEquals(200, response.statusCode());
            assertEquals("{\"runs\":[]}", response.body());
            assertEquals("application/json; charset=utf-8",
                    response.headers().firstValue("Content-Type").orElse(""));
            assertEquals("no-store", response.headers().firstValue("Cache-Control").orElse(""));
        }
    }

    @Test
    void listsAtMostTwentyRunsByDefault() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ofMinutes(5));
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();
            startRuns(execution, 25);

            HttpResponse<String> response = get(server, "/api/runs");

            assertEquals(200, response.statusCode());
            assertEquals(20, count(response.body(), "\"id\":"));
        }
    }

    @Test
    void acceptsValidLimitsAndIgnoresUnknownParameters() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ofMinutes(5));
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();
            startRuns(execution, 7);

            assertEquals(1, count(get(server, "/api/runs?limit=1").body(), "\"id\":"));
            assertEquals(5, count(get(server, "/api/runs?limit=05").body(), "\"id\":"));
            assertEquals(5, count(get(server, "/api/runs?limit=%35").body(), "\"id\":"));
            assertEquals(5, count(get(server, "/api/runs?lim%69t=5").body(), "\"id\":"));
            assertEquals(7, count(get(server, "/api/runs?limit=100").body(), "\"id\":"));
            assertEquals(5, count(get(server, "/api/runs?status=Passed&limit=5").body(), "\"id\":"));
            assertEquals(7, count(get(server, "/api/runs?LIMIT=abc").body(), "\"id\":"));
            assertEquals(5, count(get(server, "/api/runs?&&limit=5&&").body(), "\"id\":"));
            for (String query : List.of("limit=1", "limit=05", "limit=%35", "lim%69t=5", "limit=100",
                    "status=Passed", "LIMIT=abc", "&&limit=5&&")) {
                assertEquals(200, get(server, "/api/runs?" + query).statusCode(), query);
            }
        }
    }

    @Test
    void rejectsInvalidLimitsWithExactErrorBody() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ofMinutes(5));
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();
            startRuns(execution, 2);

            List<String> invalidQueries = List.of(
                    "limit=abc", "limit=0", "limit=101", "limit=1000", "limit=-1", "limit=2.5",
                    "limit=", "limit", "limit=5&limit=5", "limit=5&limit=6",
                    "limit=%2B5", "limit=+5", "limit=%EF%BC%95", "limit=%00", "limit=%25zz", "limit=%2535");
            for (String query : invalidQueries) {
                HttpResponse<String> response = get(server, "/api/runs?" + query);

                assertEquals(400, response.statusCode(), query);
                assertEquals(LIMIT_ERROR_BODY, response.body(), query);
                assertEquals("application/json; charset=utf-8",
                        response.headers().firstValue("Content-Type").orElse(""), query);
                assertEquals("no-store", response.headers().firstValue("Cache-Control").orElse(""), query);
            }
        }
    }

    @Test
    void rejectsPutDeleteAndOptionsOnRunsWithAllowHeader() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ZERO);
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();

            for (String method : List.of("PUT", "DELETE", "OPTIONS")) {
                HttpResponse<String> response = request(server, method, "/api/runs");

                assertEquals(405, response.statusCode(), method);
                assertEquals("GET, POST", response.headers().firstValue("Allow").orElse(""), method);
                assertEquals(METHOD_ERROR_BODY, response.body(), method);
            }

            HttpResponse<String> withBadLimit = request(server, "PUT", "/api/runs?limit=abc");
            assertEquals(405, withBadLimit.statusCode());
            assertEquals("GET, POST", withBadLimit.headers().firstValue("Allow").orElse(""));
            assertEquals(METHOD_ERROR_BODY, withBadLimit.body());
        }
    }

    @Test
    void headOnRunsReturns405WithAllowHeaderAndEmptyBody() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ZERO);
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();

            HttpResponse<String> response = request(server, "HEAD", "/api/runs");

            assertEquals(405, response.statusCode());
            assertEquals("GET, POST", response.headers().firstValue("Allow").orElse(""));
            assertEquals("", response.body());
        }
    }

    @Test
    void postToRunsKeepsCurrentBehaviorAndIgnoresQueryString() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ofMillis(40));
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();

            HttpResponse<String> started = postRun(server, "/api/runs", "caseId=TC-1&title=One&outcome=pass");
            HttpResponse<String> withQuery = postRun(server, "/api/runs?limit=abc",
                    "caseId=TC-2&title=Two&outcome=fail");
            HttpResponse<String> invalid = postRun(server, "/api/runs", "caseId=TC-3&title=Three&outcome=other");

            assertEquals(202, started.statusCode());
            assertEquals(202, withQuery.statusCode());
            assertTrue(withQuery.body().contains("\"status\":\"In Progress\""));
            assertEquals(400, invalid.statusCode());
            assertTrue(invalid.body().contains("\"error\""));
            assertEquals(200, get(server, "/api/health").statusCode());
            assertEquals("{\"status\":\"ok\"}", get(server, "/api/health").body());
            assertEquals(2, count(get(server, "/api/runs").body(), "\"id\":"));
        }
    }

    @Test
    void parseLimitHandlesMalformedEscapeWithoutEchoingInput() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> DashboardServer.parseLimit("limit=%zz"));

        assertEquals(ExecutionService.LIMIT_ERROR, error.getMessage());
        assertEquals("limit must be a whole number from 1 to 100.", error.getMessage());
        assertNull(error.getCause());
        assertFalse(error.getMessage().contains("%zz"));
    }

    @Test
    void parseLimitAppliesDefaultAndRules() {
        assertEquals(20, DashboardServer.parseLimit(null));
        assertEquals(20, DashboardServer.parseLimit(""));
        assertEquals(20, DashboardServer.parseLimit("status=Passed"));
        assertEquals(20, DashboardServer.parseLimit("LIMIT=abc"));
        assertEquals(5, DashboardServer.parseLimit("limit=5"));
        assertEquals(5, DashboardServer.parseLimit("limit=005"));
        assertEquals(100, DashboardServer.parseLimit("limit=100"));
        assertEquals(5, DashboardServer.parseLimit("&&limit=5&&"));
        assertEquals(5, DashboardServer.parseLimit("lim%69t=5"));
        assertEquals(5, DashboardServer.parseLimit("limit=%35"));
        assertThrows(IllegalArgumentException.class, () -> DashboardServer.parseLimit("limit=0"));
        assertThrows(IllegalArgumentException.class, () -> DashboardServer.parseLimit("limit=000"));
        assertThrows(IllegalArgumentException.class, () -> DashboardServer.parseLimit("limit=101"));
        assertThrows(IllegalArgumentException.class, () -> DashboardServer.parseLimit("limit=99999999999"));
        assertThrows(IllegalArgumentException.class, () -> DashboardServer.parseLimit("limit=%2535"));
        assertThrows(IllegalArgumentException.class, () -> DashboardServer.parseLimit("limit"));
    }

    private HttpResponse<String> get(DashboardServer server, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                URI.create("http://localhost:" + server.port() + path)).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
