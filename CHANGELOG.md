# Changelog

## 0.1.4-dev
- Added basic JSON Lines import for exporter output.
- Added a payload envelope foundation that does not change `.glog` or `.gidx`.
- Added opt-in no-op and gzip payload compression helpers.
- Added an experimental AES-GCM payload cipher interface and JDK implementation.
- Added JDBC SQL create/export/import helpers without bundling database drivers.
- Added a UI-independent log viewer paging/filtering model.
- Added a minimal CLI tool for view, export, and verify commands.
- Added Minecraft schema-only payload encoding/decoding without Minecraft dependencies.
- Added Android/JS backend architecture notes.
- Added payload, platform, and security documentation.
- Added tests for import, payload envelope, compression, encryption, SQL validation, viewer, and Minecraft codec.

## 0.1.3-dev
- Added JSON Lines export.
- Added plain text export.
- Added export ranges.
- Added export options and result model.
- Added exporter tests.

## 0.1.2-dev
- Added text helper API.
- Added record type constants.
- Added range read APIs.
- Added metadata range APIs.
- Added KDoc and manual benchmark skeleton.

## 0.1.1-dev
- Added recovery options.
- Added index repair API.
- Added partial last record repair.
- Improved verification.
- Fixed ByteArray content equality.

## 0.1.0-dev
- Initial append-only binary log store foundation.
- Added `.glog` and `.gidx` files.
- Added append/read APIs.
- Added basic tests.