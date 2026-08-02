# Native readers

The C API is the shared low-level implementation for the C++ RAII wrapper. The
Rust crate is an independent safe parser. All are read-only, experimental, and
tested against the same committed vectors as JVM. They are never loaded during
ordinary JVM use.

Run `scripts/build-native.ps1` or `.sh`. Builds occur in a unique staged
temporary tree, execute CTest and Rust fmt/Clippy/tests, then clean the tree.
Missing tools are reported; failures from installed tools stop the script.
