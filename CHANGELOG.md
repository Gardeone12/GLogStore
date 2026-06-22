# Changelog

## 0.1.5-dev
- Expanded the Minecraft payload schema to schema 2 with optional session, server, world, sender, message, body, event-summary, language, and channel fields.
- Kept schema 1 decode compatibility for existing Minecraft payloads.
- Added Minecraft record type, kind, and direction constants.
- Added Minecraft payload factory helpers for chat, command, system, and whisper entries.
- Added Minecraft LogRecord conversion helpers and append helper.
- Added Minecraft display and searchable text helpers.
- Added Minecraft schema documentation and tests for compatibility, helpers, conversion, view/search, escaping, and dependency safety.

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