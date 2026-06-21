# Platform Backends

## Current JVM Backend

The current implementation is a JVM file backend. Public opening uses
`java.nio.file.Path`, and the concrete backend uses JVM file APIs. This is a
reasonable fit for desktop/server JVM users, but it is not portable as-is to JS
or every Android storage scenario.

## Future Android Backend

An Android backend should use Android-safe file APIs and account for app storage
locations, lifecycle, and device constraints. It should not require callers to
use desktop JVM assumptions.

## Future JS Backend

A JS backend would need either a Kotlin Multiplatform split or a separate
implementation with a different storage abstraction. Browser, Node, and embedded
JS environments have different persistence models.

## Why This Is Not Implemented Yet

The project is still stabilizing the JVM API and binary format. Adding Android
or JS storage now would force early abstractions before the core behavior is
settled.

## What Must Be Split Before Kotlin Multiplatform

Before a Kotlin Multiplatform conversion, the project needs clear boundaries for:

- path and file access
- random access reads and writes
- byte buffers and checksums
- time sources
- platform-specific locking and flushing
- tests that can run against multiple storage backends

`v0.1.4-dev` keeps the current JVM API intact and documents the future split
instead of introducing unfinished Android or JS implementations.