# Compatibility policy

- Kotlin/JVM is the official reference implementation for format v1.
- Every backend must read the same `.glog` and `.gidx` compatibility vectors.
- Native and .NET implementations remain experimental even after passing the
  shared vectors; production qualification and API stability are separate gates.
- WASM is planned and must pass the same vectors before it can be listed as an
  implementation.
- A backend must preserve unknown record types, flags and payload bytes.
- No backend may invent a backend-specific on-disk format under the `.glog` or
  `.gidx` extensions.
- Format changes require updated documentation, vectors and a version decision.

Committed vectors contain real GLOG/GIDX bytes, expected JSON, per-set notes,
and SHA-256 manifests. They are generated and verified by the JVM reference.
