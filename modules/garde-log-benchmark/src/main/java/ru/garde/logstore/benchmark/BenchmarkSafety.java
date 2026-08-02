package ru.garde.logstore.benchmark;

/** Prevents benchmark setup from creating unexpectedly large fixture stores. */
public final class BenchmarkSafety {
    /** Maximum estimated fixture size accepted by the benchmark setup. */
    public static final long MAX_ESTIMATED_DATA_BYTES = 200L * 1024L * 1024L;

    /** Conservative encoded record and index overhead used by the size estimate. */
    public static final long RECORD_AND_INDEX_OVERHEAD_BYTES = 72L;

    private BenchmarkSafety() {}

    /**
     * Validates the requested fixture dimensions and returns their estimated encoded size.
     *
     * @param records number of records to generate
     * @param payloadBytes payload bytes stored in each record
     * @return estimated total encoded size in bytes
     * @throws IllegalArgumentException when an input is negative, overflows, or exceeds the limit
     */
    public static long requireSafeFixture(int records, int payloadBytes) {
        if (records < 0 || payloadBytes < 0) {
            throw new IllegalArgumentException("records and payloadBytes must not be negative");
        }
        final long estimated;
        try {
            estimated = Math.addExact(
                16L,
                Math.multiplyExact((long) records, Math.addExact(RECORD_AND_INDEX_OVERHEAD_BYTES, payloadBytes))
            );
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("Benchmark fixture size overflows a 64-bit value", exception);
        }
        if (estimated > MAX_ESTIMATED_DATA_BYTES) {
            throw new IllegalArgumentException(
                "Refusing benchmark fixture: estimatedDataBytes=" + estimated
                    + " exceeds safety limit=" + MAX_ESTIMATED_DATA_BYTES
            );
        }
        return estimated;
    }
}
