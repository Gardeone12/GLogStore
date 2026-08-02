# Binary format v1

All integers are signed, big-endian two's-complement values unless noted. File
headers are eight bytes: four ASCII magic bytes followed by version `int32=1`.

## GLOG

Magic is `GLOG`. Records follow immediately after the header.

| Relative offset | Size | Field |
|---:|---:|---|
| 0 | 4 | `storedLength` (bytes after this field) |
| 4 | 8 | positive `id` |
| 12 | 8 | `timestampMillis` |
| 20 | 4 | application `type` |
| 24 | 4 | application `flags` |
| 28 | 4 | `payloadLength` |
| 32 | N | opaque payload |
| 32+N | 4 | CRC32 |

`storedLength = 32 + N`; total indexed record length is `36 + N`. CRC32 uses
the standard polynomial `0xedb88320` and covers the bytes from `id` through the
last payload byte (it excludes `storedLength` and the CRC field itself).

IDs are positive and strictly increasing. A parser must reject negative sizes,
checked-arithmetic overflow, records beyond EOF, mismatched payload/stored
lengths, CRC mismatch, and trailing bytes that are not a complete valid record.

## GIDX

Magic is `GIDX`. Each fixed-size 36-byte entry is:

| Relative offset | Size | Field |
|---:|---:|---|
| 0 | 8 | `id` |
| 8 | 8 | `timestampMillis` |
| 16 | 4 | `type` |
| 20 | 4 | `flags` |
| 24 | 8 | GLOG record offset |
| 32 | 4 | total record length (`36 + payloadLength`) |

Index IDs must be strictly increasing; offsets must start at or after byte 8,
not overlap, and remain within GLOG. Every entry must match the record header at
its offset. Extra or incomplete index bytes are corruption.

## Recovery contract

A complete GLOG record not yet indexed is recoverable. A partial or CRC-invalid
tail is never silently accepted. Index rebuild writes, forces, and validates a
temporary sibling before atomic replacement where the filesystem supports it.

Optional `GLP1` payload envelopes are payload bytes, not part of outer format
v1. Unknown types, flags, and raw payload content are preserved.
