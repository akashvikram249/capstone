package org.example.dashboard;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    private static final String LIMIT_ERROR_BODY = "{\"error\":\"limit must be a whole number from 1 to 100.\"}";

    @Test
    void listsNoRunsAsEmptyArray() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ofSeconds(30));
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();

            HttpResponse<String> response = get(server, "/api/runs");

            assertEquals(200, response.statusCode());
            assertEquals("{\"runs\":[]}", response.body());
        }
    }

    @Test
    void listsRunsNewestFirst() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ofSeconds(30));
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();
            execution.start("TC-1", "Run 1", "pass");
            execution.start("TC-2", "Run 2", "fail");
            execution.start("TC-3", "Run 3", "pass");

            HttpResponse<String> response = get(server, "/api/runs");

            assertEquals(200, response.statusCode());
            int third = response.body().indexOf("\"title\":\"Run 3\"");
            int second = response.body().indexOf("\"title\":\"Run 2\"");
            int first = response.body().indexOf("\"title\":\"Run 1\"");
            assertTrue(third >= 0);
            assertTrue(third < second);
            assertTrue(second < first);
            assertEquals(3, countOccurrences(response.body(), "\"id\":"));
        }
    }

    @Test
    void listItemMatchesSingleRunLookup() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ofMillis(20));
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();
            String id = execution.start("TC-4", "Parity case", "fail").id();

            HttpResponse<String> single = get(server, "/api/runs/" + id);
            for (int attempt = 0; attempt < 40 && single.body().contains("In Progress"); attempt++) {
                Thread.sleep(50);
                single = get(server, "/api/runs/" + id);
            }
            assertFalse(single.body().contains("In Progress"));

            HttpResponse<String> list = get(server, "/api/runs");

            assertEquals(200, list.statusCode());
            assertEquals("{\"runs\":[" + single.body() + "]}", list.body());
        }
    }

    @Test
    void listDefaultsToTwentyAndHonoursLimit() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ofSeconds(30));
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();
            for (int index = 1; index <= 25; index++) {
                execution.start("TC-" + index, "Run " + index, "pass");
            }

            HttpResponse<String> defaultList = get(server, "/api/runs");
            HttpResponse<String> three = get(server, "/api/runs?limit=3");
            HttpResponse<String> one = get(server, "/api/runs?limit=1");
            HttpResponse<String> max = get(server, "/api/runs?limit=100");

            assertEquals(200, defaultList.statusCode());
            assertEquals(20, countOccurrences(defaultList.body(), "\"id\":"));
            assertEquals(3, countOccurrences(three.body(), "\"id\":"));
            assertEquals(1, countOccurrences(one.body(), "\"id\":"));
            assertTrue(one.body().contains("\"title\":\"Run 25\""));
            assertEquals(200, max.statusCode());
            assertEquals(25, countOccurrences(max.body(), "\"id\":"));
        }
    }

    @Test
    void listRejectsInvalidLimits() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ofSeconds(30));
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();
            execution.start("TC-1", "Run 1", "pass");

            List<String> queries = List.of(
                    "limit=0", "limit=101", "limit=abc", "limit=2.5", "limit=99999999999",
                    "limit=-1", "limit=%2B5", "limit=+5", "limit=", "limit", "limit=5&limit=7");
            for (String query : queries) {
                HttpResponse<String> response = get(server, "/api/runs?" + query);

                assertEquals(400, response.statusCode(), query);
                assertEquals(LIMIT_ERROR_BODY, response.body(), query);
            }
        }
    }

    @Test
    void listIgnoresUnknownQueryParameters() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ofSeconds(30));
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();
            execution.start("TC-1", "Run 1", "pass");
            execution.start("TC-2", "Run 2", "pass");
            execution.start("TC-3", "Run 3", "pass");

            HttpResponse<String> unknownOnly = get(server, "/api/runs?foo=1");
            HttpResponse<String> withLimit = get(server, "/api/runs?foo=1&limit=2");

            assertEquals(200, unknownOnly.statusCode());
            assertEquals(3, countOccurrences(unknownOnly.body(), "\"id\":"));
            assertEquals(200, withLimit.statusCode());
            assertEquals(2, countOccurrences(withLimit.body(), "\"id\":"));
        }
    }

    @Test
    void runsEndpointRejectsOtherMethods() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ofSeconds(30));
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();
            URI uri = URI.create("http://localhost:" + server.port() + "/api/runs");

            HttpResponse<String> put = client.send(
                    HttpRequest.newBuilder(uri).PUT(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString());
            HttpResponse<String> delete = client.send(
                    HttpRequest.newBuilder(uri).DELETE().build(),
                    HttpResponse.BodyHandlers.ofString());

            assertEquals(405, put.statusCode());
            assertEquals("GET, POST", put.headers().firstValue("Allow").orElse(""));
            assertEquals(405, delete.statusCode());
            assertEquals("GET, POST", delete.headers().firstValue("Allow").orElse(""));
        }
    }

    @Test
    void listSendsJsonAndNoStoreHeaders() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ofSeconds(30));
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();

            HttpResponse<String> response = get(server, "/api/runs");

            assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("application/json"));
            assertEquals("no-store", response.headers().firstValue("Cache-Control").orElse(""));
        }
    }

    @Test
    void postIgnoresLimitQuery() throws Exception {
        try (ExecutionService execution = new ExecutionService(Duration.ofSeconds(30));
             DashboardServer server = new DashboardServer(0, execution)) {
            server.start();
            URI uri = URI.create("http://localhost:" + server.port() + "/api/runs?limit=abc");

            HttpResponse<String> response = client.send(
                    HttpRequest.newBuilder(uri)
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            .POST(HttpRequest.BodyPublishers.ofString("caseId=TC-5&title=Query+ignored&outcome=pass"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());

            assertEquals(202, response.statusCode());
            assertTrue(response.body().contains("\"title\":\"Query ignored\""));
        }
    }

    private static int countOccurrences(String text, String token) {
        int count = 0;
        int index = text.indexOf(token);
        while (index >= 0) {
            count++;
            index = text.indexOf(token, index + token.length());
        }
        return count;
    }

    private HttpResponse<String> get(DashboardServer server, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                URI.create("http://localhost:" + server.port() + path)).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
