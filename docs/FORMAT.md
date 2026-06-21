# Binary Format

GardeLogStore currently writes two files for each store: a `.glog` data file and
a `.gidx` index file.

This is not encryption. Payload bytes are stored as plain binary data. The
format may change before a stable release, and compatibility is not guaranteed
before 1.0.0.

## `.glog`

The `.glog` file is the append-only data file. It stores the file header and the
complete binary records.

Header:

- magic value: `GLOG`
- format version: `1`

Each record contains:

- record length
- id
- timestampMillis
- type
- flags
- payload length
- payload bytes
- CRC32

The CRC32 covers the stored record body after the record length field and before
the checksum field.

## `.gidx`

The `.gidx` file is the index file. It stores one metadata entry per record so
the JVM backend can perform indexed reads and range reads without scanning the
whole `.glog` file.

Header:

- magic value: `GIDX`
- format version: `1`

Each index entry contains:

- id
- timestampMillis
- type
- flags
- offset
- length
