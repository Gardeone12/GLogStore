# C reader (experimental)

`native/c-api` is a C99 read-only format-v1 parser. It validates headers,
records, CRC32, increasing IDs, and full data/index correspondence. It supports
lookup, ranges, and tail reads.

`glog_open` owns its file until `glog_close`. Record payloads and
record arrays returned by the API are heap allocated; release them with
`glog_record_free` or `glog_records_free`. Status codes never transfer
ownership after failure. CTest consumes the shared vectors.
