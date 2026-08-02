# Kotlin API

`GardeLogStore` is the public store abstraction. `open` resolves its provider by
SPI, so applications normally depend on `garde-log-jvm`. Use `LogStoreOptions`
for recovery, read-only mode, write limits, list limits, and durability.

Payload-returning list methods are bounded. `records(startId, limit)` and
`metadata(startId, limit)` expose lazy sequences for incremental traversal.
`verify` never mutates; repair calls and writable open can mutate. Returned and
appended payload arrays are copied at API boundaries.
