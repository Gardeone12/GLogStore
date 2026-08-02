# Web/WASM status: planned

No browser viewer is shipped. A future local-only viewer should use a WASM-safe
parser, accept explicit user-selected GLOG/GIDX files, enforce input limits,
display verify results and paged records, and never upload files. The current
Rust parser still uses filesystem APIs and is not yet a WASM implementation.
