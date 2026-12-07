package org.example.dashboard;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExecutionServiceTest {
    @Test
    void runTransitionsFromInProgressToPassed() throws Exception {
        try (ExecutionService service = new ExecutionService(Duration.ofMillis(70))) {
            ExecutionService.RunResult started = service.start("TC-1", "Sign in", "pass");

            assertEquals("In Progress", started.status());
            assertEquals("", started.failureDetails());

            TimeUnit.MILLISECONDS.sleep(130);
            ExecutionService.RunResult completed = service.find(started.id());

            assertNotNull(completed);
            assertEquals("Passed", completed.status());
            assertTrue(completed.durationMs() >= 0);
            assertNotNull(completed.timestamp());
            assertEquals("", completed.failureDetails());
        }
    }

    @Test
    void failedRunIncludesActionableFailureDetails() throws Exception {
        try (ExecutionService service = new ExecutionService(Duration.ZERO)) {
            ExecutionService.RunResult started = service.start("TC-2", "Checkout", "fail");
            TimeUnit.MILLISECONDS.sleep(30);

            ExecutionService.RunResult completed = service.find(started.id());

            assertEquals("Failed", completed.status());
            assertFalse(completed.failureDetails().isBlank());
        }
    }

    @Test
    void rejectsMissingFieldsUnsupportedOutcomesAndOversizedNames() {
        try (ExecutionService service = new ExecutionService(Duration.ZERO)) {
            assertThrows(IllegalArgumentException.class, () -> service.start("", "Sign in", "pass"));
            assertThrows(IllegalArgumentException.class, () -> service.start("TC-1", "Sign in", "maybe"));
            assertThrows(IllegalArgumentException.class,
                    () -> service.start("TC-1", "x".repeat(121), "pass"));
        }
    }

    @Test
    void unknownRunReturnsNull() {
        try (ExecutionService service = new ExecutionService(Duration.ZERO)) {
            assertNull(service.find("missing"));
        }
    }

    @Test
    void listIsEmptyForNewService() {
        try (ExecutionService service = new ExecutionService(Duration.ofSeconds(30))) {
            assertTrue(service.list(20).isEmpty());
        }
    }

    @Test
    void listReturnsNewestFirst() {
        try (ExecutionService service = new ExecutionService(Duration.ofSeconds(30))) {
            String first = service.start("TC-1", "Run 1", "pass").id();
            String second = service.start("TC-2", "Run 2", "fail").id();
            String third = service.start("TC-3", "Run 3", "pass").id();

            List<ExecutionService.RunResult> results = service.list(10);

            assertEquals(List.of(third, second, first), results.stream().map(ExecutionService.RunResult::id).toList());
            assertEquals("Run 3", results.get(0).title());
        }
    }

    @Test
    void listKeepsStartOrderForRunsStartedBackToBack() {
        try (ExecutionService service = new ExecutionService(Duration.ofSeconds(30))) {
            List<String> startedIds = new ArrayList<>();
            for (int index = 0; index < 50; index++) {
                startedIds.add(service.start("TC-" + index, "Run " + index, "pass").id());
            }
            Collections.reverse(startedIds);

            List<String> listedIds = service.list(50).stream().map(ExecutionService.RunResult::id).toList();

            assertEquals(startedIds, listedIds);
        }
    }

    @Test
    void listHonoursLimit() {
        try (ExecutionService service = new ExecutionService(Duration.ofSeconds(30))) {
            service.start("TC-1", "Run 1", "pass");
            service.start("TC-2", "Run 2", "pass");
            String newest = service.start("TC-3", "Run 3", "pass").id();

            List<ExecutionService.RunResult> limited = service.list(2);

            assertEquals(2, limited.size());
            assertEquals(newest, limited.get(0).id());
            assertEquals(3, service.list(100).size());
        }
    }

    @Test
    void listRejectsNonPositiveLimit() {
        try (ExecutionService service = new ExecutionService(Duration.ZERO)) {
            assertThrows(IllegalArgumentException.class, () -> service.list(0));
            assertThrows(IllegalArgumentException.class, () -> service.list(-1));
        }
    }

    @Test
    void listItemsMatchFindIdentityFields() {
        try (ExecutionService service = new ExecutionService(Duration.ofSeconds(30))) {
            String id = service.start("TC-7", "Profile page", "fail").id();

            ExecutionService.RunResult listed = service.list(1).get(0);
            ExecutionService.RunResult found = service.find(id);

            assertEquals(found.id(), listed.id());
            assertEquals(found.caseId(), listed.caseId());
            assertEquals(found.title(), listed.title());
            assertEquals(found.timestamp(), listed.timestamp());
        }
    }
}
