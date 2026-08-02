package ru.garde.logstore.benchmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class BenchmarkSafetyTest {
    @Test
    void acceptsLargestSmokeScenario() {
        assertEquals(134_226_960L, BenchmarkSafety.requireSafeFixture(128, 1_048_576));
    }

    @Test
    void rejectsTerabyteCartesianProductBeforeSetup() {
        assertThrows(
            IllegalArgumentException.class,
            () -> BenchmarkSafety.requireSafeFixture(1_000_000, 1_048_576)
        );
    }
}
