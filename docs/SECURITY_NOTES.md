# Security notes

GardeLogStore is persistence, not a security boundary. Raw payloads are stored
as supplied. CRC32 detects accidental corruption; it is not a MAC and does not
protect against an attacker who can rewrite files.

Store names are restricted to one filename component in JVM, C++ and .NET APIs.
Callers must also protect the containing directory with OS permissions. A writer
lock coordinates cooperating processes but is not access control.

Parsers validate headers, versions, positive IDs, declared sizes, checked offset
arithmetic, CRCs, index ordering/overlap, and configurable allocation limits.
JSONL import limits line and decoded payload sizes. Gzip decode has an output cap
to resist expansion bombs. Viewer text decode uses strict UTF-8 and does not
treat arbitrary binary payloads as text.

The AES-GCM helper is experimental and unaudited. It supports associated data,
requires AES keys of 128/192/256 bits and a 12-byte generated IV, and clears
temporary IV/ciphertext buffers where practical. Key storage, rotation, nonce
policy across backups, secret erasure, and authorization remain the caller's
responsibility. Do not log keys or sensitive plaintext.

Import/export temporary files are unique siblings and cleaned after failure.
Export only replaces the destination at completion. Repair can truncate data;
it therefore requires an explicit API argument or CLI `--yes` and should be
preceded by a backup.
