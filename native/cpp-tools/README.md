# C++ CLI tools

Status: **experimental**. Kotlin/JVM remains the main backend.

The real CLI supports:

- `glog-cli verify <directory> <name>`
- `glog-cli paths <directory> <name>`

It links the experimental C++ wrapper. Full record viewing/export will be added
after the format-v1 parser.

Build:

```sh
cmake -S . -B build
cmake --build build
```
