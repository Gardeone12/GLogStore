# Rust reader (experimental)

`native/rust-core` is a safe, dependency-free read-only parser for format v1.
It has typed errors, checked arithmetic, CRC32, index verification, iterator,
lookup, range, and tail APIs. The library contains no `unsafe` block. Unit and
property tests consume shared vectors; `fuzz/` is a separate cargo-fuzz package,
whose only external dependency is the fuzzing runtime.

The current API scans GLOG metadata into a vector at open, so very large-store
memory behavior needs more qualification before this reader can leave
experimental status.
