# C reader (experimental)

`native/c-api` is a C99 read-only format-v1 parser. It validates headers,
records, CRC32, increasing IDs, and full data/index correspondence. It supports
lookup, ranges, and tail reads.

`garde_log_open` owns its file until `garde_log_close`. Record payloads and
record arrays returned by the API are heap allocated; release them with
`garde_log_record_free` or `garde_log_records_free`. Status codes never transfer
ownership after failure. CTest consumes the shared vectors.
