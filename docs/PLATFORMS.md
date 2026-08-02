# Platforms

- Windows/Linux JVM: reference Java 21 backend.
- Minecraft 1.21.x integrations: JVM backend plus dependency-free schema module;
  platform component conversion stays in the mod/plugin.
- C/C++/Rust/.NET 8: experimental read-only parsers.
- Android: planned isolated SDK module; no runtime placeholder is published.
- Browser/WASM: planned local-file viewer; no current implementation.

CI covers Windows and Ubuntu plus a Windows path containing spaces and Unicode.
macOS/native platform qualification remains future work.
