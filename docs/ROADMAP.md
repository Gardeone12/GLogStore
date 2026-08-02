# Roadmap

## Before 1.0

- broaden crash/fault-injection tests around short writes and failed rollback;
- add long-running multi-process and very-large-index qualification;
- add a tested JDBC database matrix without bundling drivers;
- improve public KDoc/Javadoc and migration policy;
- run sustained fuzzing and publish reproducible benchmark baselines;
- qualify experimental C/C++/Rust/.NET readers on more operating systems.

## Planned platforms

Android needs a separate SDK-dependent module with app-internal storage,
background I/O, lifecycle-safe close, and filesystem abstraction tests. It must
not make the ordinary JVM build require Android SDK.

Web/WASM is not implemented. The preferred design compiles the safe Rust parser
to WASM, reads user-selected files locally, caps file sizes, and paginates
results without uploading data. Until those tests exist, Web remains roadmap.
