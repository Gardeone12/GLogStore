# Polyglot roadmap

Completed foundation: documented v1 layout, deterministic valid/corrupt vectors,
full read-only C/C++/Rust/.NET parsers, common lookup/range/verify behavior, and
cross-platform build scripts.

Next qualification work: sustained fuzzing, multi-gigabyte indexes, API/ABI
versioning, platform packaging, Windows Unicode support in the narrow C ABI, and
additional OS CI. Write/repair paths remain JVM-only. Android and Web remain
planned until real implementations and shared-vector tests exist.
