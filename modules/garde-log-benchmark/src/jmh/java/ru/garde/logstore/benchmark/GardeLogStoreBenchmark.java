package ru.garde.logstore.benchmark;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;
import ru.garde.logstore.core.DurabilityMode;
import ru.garde.logstore.javaapi.JavaGardeLogStore;

@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 3)
@Measurement(iterations = 5)
public class GardeLogStoreBenchmark {
    @State(Scope.Benchmark)
    public static class LargeIndexState extends SeededState {
        @Param({"10000", "1000000"})
        public int initialRecords;

        @Param({"0", "100"})
        public int payloadBytes;

        @Setup(Level.Trial)
        public void setup() throws IOException {
            seed(initialRecords, payloadBytes, "large-index");
        }
    }

    @State(Scope.Benchmark)
    public static class LargePayloadState extends SeededState {
        @Param({"1000x4096", "128x1048576"})
        public String scenario;

        @Setup(Level.Trial)
        public void setup() throws IOException {
            var parameters = Scenario.parse(scenario);
            seed(parameters.records(), parameters.payloadBytes(), "large-payload");
        }
    }

    @State(Scope.Benchmark)
    public static class VerifyScanState extends SeededState {
        @Param({"200000x100", "10000x4096"})
        public String scenario;

        @Setup(Level.Trial)
        public void setup() throws IOException {
            var parameters = Scenario.parse(scenario);
            seed(parameters.records(), parameters.payloadBytes(), "verify-scan");
        }
    }

    @State(Scope.Benchmark)
    public static class SmokeState extends SeededState {
        @Param({"100000x100", "128x1048576"})
        public String scenario;

        @Setup(Level.Trial)
        public void setup() throws IOException {
            var parameters = Scenario.parse(scenario);
            seed(parameters.records(), parameters.payloadBytes(), "smoke");
        }
    }

    @State(Scope.Thread)
    public static class AppendState extends TemporaryState {
        @Param({"0", "100", "4096", "1048576"})
        public int payloadBytes;

        private byte[] payload;
        private JavaGardeLogStore normal;
        private JavaGardeLogStore forced;

        @Setup(Level.Invocation)
        public void setup() throws IOException {
            BenchmarkSafety.requireSafeFixture(1, payloadBytes);
            directory = Files.createTempDirectory("gardelogstore-jmh-append-");
            payload = new byte[payloadBytes];
            normal = JavaGardeLogStore.builder(directory, "normal")
                .durability(DurabilityMode.NONE)
                .open();
            forced = JavaGardeLogStore.builder(directory, "forced")
                .durability(DurabilityMode.DATA_AND_INDEX)
                .open();
        }

        @TearDown(Level.Invocation)
        public void tearDownInvocation() throws IOException {
            normal.close();
            forced.close();
            cleanup();
        }
    }

    @Benchmark
    public Object readById(LargeIndexState state) {
        return state.store.readById(Math.max(1, state.initialRecords / 2));
    }

    @Benchmark
    public Object readLast(LargeIndexState state) {
        return state.store.readLast(100);
    }

    @Benchmark
    public Object openLargeIndex(LargeIndexState state) {
        try (var opened = JavaGardeLogStore.builder(state.directory, state.storeName)
            .readOnly(true)
            .verifyOnOpen(false)
            .open()) {
            return opened.readLast(1);
        }
    }

    @Benchmark
    public Object readLargePayload(LargePayloadState state) {
        return state.store.readLast(1);
    }

    @Benchmark
    public Object sequentialScan(VerifyScanState state) {
        return state.store.readRange(1, state.recordCount);
    }

    @Benchmark
    public Object verify(VerifyScanState state) {
        return state.store.verify();
    }

    @Benchmark
    public long append(AppendState state) {
        return state.normal.append(1, state.payload, 1L, 0);
    }

    @Benchmark
    public long appendForced(AppendState state) {
        return state.forced.append(1, state.payload, 1L, 0);
    }

    @Benchmark
    public Object smokeVerify(SmokeState state) {
        return state.store.verify();
    }

    private abstract static class TemporaryState {
        protected Path directory;

        protected void cleanup() throws IOException {
            if (directory == null || !Files.exists(directory)) {
                return;
            }
            try (var paths = Files.walk(directory)) {
                paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException exception) {
                        throw new IllegalStateException(exception);
                    }
                });
            }
        }
    }

    private abstract static class SeededState extends TemporaryState {
        protected JavaGardeLogStore store;
        protected String storeName;
        protected int recordCount;

        protected void seed(int records, int payloadBytes, String name) throws IOException {
            BenchmarkSafety.requireSafeFixture(records, payloadBytes);
            recordCount = records;
            storeName = name;
            directory = Files.createTempDirectory("gardelogstore-jmh-" + name + "-");
            var payload = new byte[payloadBytes];
            try (var writer = JavaGardeLogStore.builder(directory, storeName)
                .durability(DurabilityMode.NONE)
                .open()) {
                for (var index = 0; index < records; index++) {
                    writer.append(1, payload, index + 1L, 0);
                }
            }
            store = JavaGardeLogStore.builder(directory, storeName)
                .readOnly(true)
                .verifyOnOpen(false)
                .maxListRecords(Math.max(100, records))
                .open();
        }

        @TearDown(Level.Trial)
        public void tearDown() throws IOException {
            if (store != null) {
                store.close();
            }
            cleanup();
        }
    }

    private record Scenario(int records, int payloadBytes) {
        private static Scenario parse(String value) {
            var separator = value.indexOf('x');
            if (separator <= 0 || separator == value.length() - 1) {
                throw new IllegalArgumentException("Invalid benchmark scenario: " + value);
            }
            return new Scenario(
                Integer.parseInt(value.substring(0, separator)),
                Integer.parseInt(value.substring(separator + 1))
            );
        }
    }
}
