# Android status: planned

There is no Android runtime backend or placeholder class in JVM artifacts.
Android work requires a separate module so normal Java 21 builds never require
Android SDK. The intended adapter uses app-internal files by default, performs
disk I/O off the main thread, owns lifecycle-safe close, and tests its filesystem
abstraction. Storage Access Framework support belongs in that module, not core.
