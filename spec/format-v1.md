# GardeLogStore binary format v1

This document records the format currently produced by the Kotlin/JVM
reference implementation. All integers are signed, big-endian values unless
stated otherwise. Byte offsets below are relative to the start of a structure.

The format is not encryption. Payload bytes are stored exactly as supplied.
Before 1.0, incompatible format changes remain possible, but they require a
documented version change and updated compatibility vectors.

## `.glog`

The 8-byte file header is:

| Offset | Size | Field |
|---:|---:|---|
| 0 | 4 | ASCII magic `GLOG` |
| 4 | 4 | format version, currently `1` |

Records follow without padding. Each record is `36 + payloadLength` bytes:

| Offset | Size | Field |
|---:|---:|---|
| 0 | 4 | stored record length (`32 + payloadLength`, excluding this field) |
| 4 | 8 | positive record id |
| 12 | 8 | timestamp in milliseconds |
| 20 | 4 | caller-defined type |
| 24 | 4 | caller-defined flags |
| 28 | 4 | payload length |
| 32 | N | payload bytes |
| 32 + N | 4 | CRC32 |

CRC32 covers bytes from the record id through the final payload byte. It does
not include the stored record length or the CRC32 field itself. The unsigned
32-bit CRC value is stored in the four bytes of a JVM `Int`.

Record ids must be positive and monotonically increasing. Unknown type and flag
values are preserved.

## `.gidx`

The 8-byte file header is:

| Offset | Size | Field |
|---:|---:|---|
| 0 | 4 | ASCII magic `GIDX` |
| 4 | 4 | format version, currently `1` |

Each fixed-size index entry is 36 bytes:

| Offset | Size | Field |
|---:|---:|---|
| 0 | 8 | record id |
| 8 | 8 | timestamp in milliseconds |
| 16 | 4 | type |
| 20 | 4 | flags |
| 24 | 8 | byte offset of the record in `.glog` |
| 32 | 4 | total record length, including the leading length field |

The index is derived data. A backend may rebuild it from valid `.glog` records,
but must not reinterpret payload bytes while doing so.

## Payload rules

Payload is opaque binary data. Optional helpers such as the `GLP1` payload
envelope live inside the payload and do not alter this outer format.

## Compatibility promise

Every backend targets these bytes. A backend may expose fewer experimental
operations, but it may not use a private variant while calling it format v1.
