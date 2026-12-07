package org.example.dashboard;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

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

    // US-107: listRecent tests.

    /** Test-only clock that returns preset instants in sequence; the last one repeats once exhausted. */
    static final class PresetClock extends Clock {
        private final List<Instant> instants;
        private final AtomicInteger next = new AtomicInteger();

        PresetClock(Instant... instants) {
            if (instants.length == 0) {
                throw new IllegalArgumentException("At least one instant is required.");
            }
            this.instants = List.of(instants);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            int index = Math.min(next.getAndIncrement(), instants.size() - 1);
            return instants.get(index);
        }
    }

    private static final Instant BASE = Instant.parse("2024-01-01T00:00:00Z");

    private static List<String> caseIds(List<ExecutionService.RunResult> results) {
        List<String> ids = new ArrayList<>();
        for (ExecutionService.RunResult result : results) {
            ids.add(result.caseId());
        }
        return ids;
    }

    @Test
    void listRecentReturnsNewestFirstByInstant() {
        Clock clock = new PresetClock(BASE, BASE.plusSeconds(1), BASE.plusSeconds(2));
        try (ExecutionService service = new ExecutionService(Duration.ZERO, clock)) {
            service.start("TC-1", "One", "pass");
            service.start("TC-2", "Two", "pass");
            service.start("TC-3", "Three", "fail");

            assertEquals(List.of("TC-3", "TC-2", "TC-1"), caseIds(service.listRecent(10)));
        }
    }

    @Test
    void listRecentOrdersByInstantNotByTimestampString() {
        Instant whole = Instant.parse("2024-01-01T00:00:00Z");
        Instant fraction = Instant.parse("2024-01-01T00:00:00.500Z");
        // The string "...:00.500Z" sorts before "...:00Z", but the instant is later.
        assertTrue(fraction.toString().compareTo(whole.toString()) < 0);
        assertTrue(fraction.isAfter(whole));

        // The later instant is created first, so neither string order nor creation order yields this result.
        Clock clock = new PresetClock(fraction, whole);
        try (ExecutionService service = new ExecutionService(Duration.ZERO, clock)) {
            service.start("TC-LATER", "Later instant", "pass");
            service.start("TC-EARLIER", "Earlier instant", "pass");

            List<ExecutionService.RunResult> results = service.listRecent(10);

            assertEquals(List.of("TC-LATER", "TC-EARLIER"), caseIds(results));
            assertEquals(fraction.toString(), results.get(0).timestamp());
        }
    }

    @Test
    void listRecentBreaksTiesByReverseCreationOrder() {
        Clock fixed = Clock.fixed(BASE, ZoneOffset.UTC);
        try (ExecutionService service = new ExecutionService(Duration.ZERO, fixed)) {
            for (int index = 1; index <= 5; index++) {
                service.start("TC-" + index, "Case " + index, "pass");
            }

            assertEquals(List.of("TC-5", "TC-4", "TC-3", "TC-2", "TC-1"), caseIds(service.listRecent(10)));
        }
    }

    @Test
    void listRecentAppliesLimit() {
        Clock clock = new PresetClock(BASE, BASE.plusSeconds(1), BASE.plusSeconds(2), BASE.plusSeconds(3));
        try (ExecutionService service = new ExecutionService(Duration.ZERO, clock)) {
            for (int index = 1; index <= 4; index++) {
                service.start("TC-" + index, "Case " + index, "pass");
            }

            assertEquals(List.of("TC-4"), caseIds(service.listRecent(1)));
            assertEquals(List.of("TC-4", "TC-3"), caseIds(service.listRecent(2)));
            assertEquals(4, service.listRecent(100).size());
        }
    }

    @Test
    void listRecentRejectsLimitsOutsideOneToOneHundred() {
        try (ExecutionService service = new ExecutionService(Duration.ZERO)) {
            for (int invalid : new int[] {0, -1, 101}) {
                IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                        () -> service.listRecent(invalid));
                assertEquals(ExecutionService.LIMIT_ERROR, error.getMessage());
                assertEquals("limit must be a whole number from 1 to 100.", error.getMessage());
            }
        }
    }

    @Test
    void listRecentAcceptsBoundaryLimits() {
        try (ExecutionService service = new ExecutionService(Duration.ZERO)) {
            service.start("TC-1", "One", "pass");

            assertEquals(1, service.listRecent(1).size());
            assertEquals(1, service.listRecent(100).size());
        }
    }

    @Test
    void listRecentReturnsEmptyListWhenNoRuns() {
        try (ExecutionService service = new ExecutionService(Duration.ZERO)) {
            assertTrue(service.listRecent(1).isEmpty());
            assertTrue(service.listRecent(ExecutionService.DEFAULT_LIST_LIMIT).isEmpty());
        }
    }

    @Test
    void defaultListLimitReturnsTwentyOfMoreThanTwentyRuns() {
        assertEquals(20, ExecutionService.DEFAULT_LIST_LIMIT);
        assertEquals(100, ExecutionService.MAX_LIST_LIMIT);
        try (ExecutionService service = new ExecutionService(Duration.ZERO)) {
            for (int index = 1; index <= 25; index++) {
                service.start("TC-" + index, "Case " + index, "pass");
            }

            List<ExecutionService.RunResult> results = service.listRecent(ExecutionService.DEFAULT_LIST_LIMIT);

            assertEquals(20, results.size());
            assertEquals("TC-25", results.get(0).caseId());
        }
    }

    @Test
    void listRecentItemsCarryExistingRunFields() {
        try (ExecutionService service = new ExecutionService(Duration.ofMinutes(5), Clock.fixed(BASE, ZoneOffset.UTC))) {
            ExecutionService.RunResult started = service.start("TC-7", "Seven", "pass");

            ExecutionService.RunResult listed = service.listRecent(1).get(0);

            assertEquals(started.id(), listed.id());
            assertEquals("TC-7", listed.caseId());
            assertEquals("Seven", listed.title());
            assertEquals("In Progress", listed.status());
            assertTrue(listed.durationMs() >= 0);
            assertEquals(BASE.toString(), listed.timestamp());
            assertEquals("", listed.failureDetails());
            assertEquals(7, ExecutionService.RunResult.class.getRecordComponents().length);
        }
    }

    @Test
    void listRecentReturnsSnapshotThatLaterRunsDoNotChange() {
        try (ExecutionService service = new ExecutionService(Duration.ZERO)) {
            service.start("TC-1", "One", "pass");
            List<ExecutionService.RunResult> snapshot = service.listRecent(10);
            assertEquals(1, snapshot.size());

            service.start("TC-2", "Two", "pass");

            assertEquals(1, snapshot.size());
            assertEquals(2, service.listRecent(10).size());
        }
    }

    @Test
    void listRecentOrdersNewestFirstByStartInstantNotCreationOrder() {
        PresetClock clock = new PresetClock(BASE.plusSeconds(1), BASE.plusSeconds(2), BASE);
        try (ExecutionService service = new ExecutionService(Duration.ofMinutes(5), clock)) {
            service.start("TC-1", "One", "pass");
            service.start("TC-2", "Two", "pass");
            service.start("TC-3", "Three", "pass");

            assertEquals(List.of("TC-2", "TC-1", "TC-3"), caseIds(service.listRecent(10)));
        }
    }

    @Test
    void listRecentComparesInstantsNotTimestampStrings() {
        PresetClock clock = new PresetClock(BASE, BASE.plusMillis(500));
        try (ExecutionService service = new ExecutionService(Duration.ofMinutes(5), clock)) {
            service.start("TC-1", "Earlier", "pass");
            service.start("TC-2", "Later by half a second", "pass");

            List<ExecutionService.RunResult> runs = service.listRecent(10);

            assertEquals(List.of("TC-2", "TC-1"), caseIds(runs));
            assertEquals("2024-01-01T00:00:00.500Z", runs.get(0).timestamp());
            assertEquals("2024-01-01T00:00:00Z", runs.get(1).timestamp());
            // As strings the later run sorts first alphabetically-lowest, which is the trap this test guards.
            assertTrue(runs.get(0).timestamp().compareTo(runs.get(1).timestamp()) < 0);
        }
    }

    @Test
    void listRecentTruncatesToLimit() {
        try (ExecutionService service = new ExecutionService(Duration.ofMinutes(5), Clock.fixed(BASE, ZoneOffset.UTC))) {
            for (int number = 1; number <= 5; number++) {
                service.start("TC-" + number, "Run " + number, "pass");
            }

            assertEquals(List.of("TC-5", "TC-4", "TC-3"), caseIds(service.listRecent(3)));
        }
    }

    @Test
    void listRecentAcceptsBoundaryLimitsOneAndOneHundred() {
        try (ExecutionService service = new ExecutionService(Duration.ofMinutes(5), Clock.fixed(BASE, ZoneOffset.UTC))) {
            service.start("TC-1", "One", "pass");
            service.start("TC-2", "Two", "pass");

            assertEquals(1, service.listRecent(1).size());
            assertEquals(2, service.listRecent(ExecutionService.MAX_LIST_LIMIT).size());
        }
    }

    @Test
    void listRecentReturnsEmptyListWhenNoRunsExist() {
        try (ExecutionService service = new ExecutionService(Duration.ZERO)) {
            assertTrue(service.listRecent(ExecutionService.DEFAULT_LIST_LIMIT).isEmpty());
        }
    }

    @Test
    void listRecentDefaultLimitConstantReturnsTwentyNewestOfTwentyFive() {
        assertEquals(20, ExecutionService.DEFAULT_LIST_LIMIT);
        assertEquals(100, ExecutionService.MAX_LIST_LIMIT);
        try (ExecutionService service = new ExecutionService(Duration.ofMinutes(5), Clock.fixed(BASE, ZoneOffset.UTC))) {
            for (int number = 1; number <= 25; number++) {
                service.start("TC-" + number, "Run " + number, "pass");
            }

            List<ExecutionService.RunResult> runs = service.listRecent(ExecutionService.DEFAULT_LIST_LIMIT);

            assertEquals(20, runs.size());
            assertEquals("TC-25", runs.get(0).caseId());
            assertEquals("TC-6", runs.get(19).caseId());
        }
    }

    @Test
    void listRecentItemsExposeExistingRecordComponentsOnly() {
        try (ExecutionService service = new ExecutionService(Duration.ofMinutes(5), Clock.fixed(BASE, ZoneOffset.UTC))) {
            ExecutionService.RunResult started = service.start("TC-1", "One", "fail");

            ExecutionService.RunResult listed = service.listRecent(1).get(0);

            assertEquals(started.id(), listed.id());
            assertEquals("TC-1", listed.caseId());
            assertEquals("One", listed.title());
            assertEquals("In Progress", listed.status());
            assertTrue(listed.durationMs() >= 0);
            assertEquals("2024-01-01T00:00:00Z", listed.timestamp());
            assertEquals("", listed.failureDetails());
            assertEquals(7, ExecutionService.RunResult.class.getRecordComponents().length);
        }
    }

    @Test
    void listRecentSnapshotIsNotChangedByLaterRuns() {
        try (ExecutionService service = new ExecutionService(Duration.ofMinutes(5), Clock.fixed(BASE, ZoneOffset.UTC))) {
            service.start("TC-1", "One", "pass");
            List<ExecutionService.RunResult> before = service.listRecent(10);

            service.start("TC-2", "Two", "pass");

            assertEquals(1, before.size());
            assertEquals("TC-1", before.get(0).caseId());
            assertEquals(2, service.listRecent(10).size());
        }
    }
}
