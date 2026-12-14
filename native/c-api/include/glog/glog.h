#ifndef GLOG_H
#define GLOG_H

#include <stddef.h>
#include <stdint.h>

#if defined(_WIN32) && !defined(GLOG_STATIC)
#if defined(GLOG_EXPORTS)
#define GLOG_API __declspec(dllexport)
#else
#define GLOG_API __declspec(dllimport)
#endif
#else
#define GLOG_API
#endif

#ifdef __cplusplus
extern "C" {
#endif

typedef enum glog_status {
    GLOG_OK = 0,
    GLOG_ERROR = 1,
    GLOG_INVALID_ARGUMENT = 2,
    GLOG_IO_ERROR = 3,
    GLOG_BAD_MAGIC = 4,
    GLOG_UNSUPPORTED = 5,
    GLOG_CORRUPT = 6,
    GLOG_OUT_OF_MEMORY = 7
} glog_status;

typedef enum glog_issue_kind {
    GLOG_ISSUE_NONE = 0,
    GLOG_ISSUE_INVALID_MAGIC = 1,
    GLOG_ISSUE_UNSUPPORTED_VERSION = 2,
    GLOG_ISSUE_INVALID_ID = 3,
    GLOG_ISSUE_DUPLICATE_ID = 4,
    GLOG_ISSUE_NON_MONOTONIC_ID = 5,
    GLOG_ISSUE_PARTIAL_LAST_RECORD = 6,
    GLOG_ISSUE_INVALID_LENGTH = 7,
    GLOG_ISSUE_CRC_MISMATCH = 8,
    GLOG_ISSUE_INDEX_CORRUPT = 9,
    GLOG_ISSUE_INDEX_OUT_OF_SYNC = 10
} glog_issue_kind;

typedef struct glog_record {
    int64_t id;
    int64_t timestamp_millis;
    int32_t type;
    int32_t flags;
    uint8_t* payload;
    size_t payload_len;
} glog_record;

typedef struct glog_verify_result {
    int ok;
    glog_issue_kind issue_kind;
    uint64_t record_count;
    uint64_t index_entry_count;
    int issue_count;
    char message[256];
} glog_verify_result;

typedef struct glog_reader glog_reader;

/* Opens and fully validates the GLOG stream. The returned handle owns a FILE. */
GLOG_API glog_status glog_open(const char* path, glog_reader** out_reader);

#if defined(_WIN32)
/* Opens a Windows Unicode path without conversion through the active code page. */
GLOG_API glog_status glog_open_w(const wchar_t* path, glog_reader** out_reader);
#endif

/* Releases a reader. Passing NULL is allowed. */
GLOG_API void glog_close(glog_reader* reader);

GLOG_API uint64_t glog_record_count(const glog_reader* reader);
GLOG_API const char* glog_reader_error(const glog_reader* reader);

/* Allocates out_record->payload on success. Release it with glog_record_free. */
GLOG_API glog_status glog_read_by_id(
    glog_reader* reader,
    int64_t id,
    glog_record* out_record,
    int* out_found
);

GLOG_API glog_status glog_read_last(
    glog_reader* reader,
    size_t limit,
    glog_record** out_records,
    size_t* out_count
);

GLOG_API glog_status glog_read_range(
    glog_reader* reader,
    int64_t start_id,
    size_t limit,
    glog_record** out_records,
    size_t* out_count
);

GLOG_API void glog_record_free(glog_record* record);
GLOG_API void glog_records_free(glog_record* records, size_t count);

GLOG_API glog_status glog_verify_store(
    const char* glog_path,
    const char* gidx_path,
    glog_verify_result* out_result
);

GLOG_API glog_status glog_verify_file(
    const char* path,
    glog_verify_result* out_result
);

GLOG_API glog_status glog_read_magic(const char* path, char out_magic[5]);
GLOG_API const char* glog_status_name(glog_status status);
GLOG_API const char* glog_issue_kind_name(glog_issue_kind kind);

#ifdef __cplusplus
}
#endif

#endif
