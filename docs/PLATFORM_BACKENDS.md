# Platform backend boundaries

The public API models records and operations; filesystem semantics stay in the
JVM provider. A backend must define random access, writer exclusion, flushing,
atomic replacement, and close behavior rather than pretending all platforms
share `java.nio.file` guarantees.

Android needs app-storage and lifecycle abstractions. Web needs user-selected
local files, size limits, and a memory-safe parser. Neither is part of the
current Gradle runtime graph. Native readers are separate projects rather than
mandatory bridges; experimental JVM bridge descriptors are opt-in only.
