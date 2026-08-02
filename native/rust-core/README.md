# Rust core

Experimental safe read-only format-v1 parser. It is dependency-free, contains
no unsafe code, and implements typed errors, CRC/index validation, iteration,
lookup, ranges, and tail reads. Run `cargo fmt --check`, Clippy with warnings as
errors, and `cargo test`. The separate `fuzz/` package is for cargo-fuzz.
