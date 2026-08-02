#ifndef GARDE_LOG_H
#define GARDE_LOG_H

#include <stddef.h>
#include <stdint.h>

#if defined(_WIN32) && !defined(GARDE_LOG_STATIC)
#if defined(GARDE_LOG_EXPORTS)
#define GARDE_LOG_API __declspec(dllexport)
#else
#define GARDE_LOG_API __declspec(dllimport)
#endif
#else
#define GARDE_LOG_API
#endif

#ifdef __cplusplus
extern "C" {
#endif

typedef enum garde_log_status {
    GARDE_LOG_OK = 0,
    GARDE_LOG_ERROR = 1,
    GARDE_LOG_INVALID_ARGUMENT = 2,
    GARDE_LOG_IO_ERROR = 3,
    GARDE_LOG_BAD_MAGIC = 4,
    GARDE_LOG_UNSUPPORTED = 5,
    GARDE_LOG_CORRUPT = 6,
    GARDE_LOG_OUT_OF_MEMORY = 7
} garde_log_status;

typedef enum garde_log_issue_kind {
    GARDE_LOG_ISSUE_NONE = 0,
    GARDE_LOG_ISSUE_INVALID_MAGIC = 1,
    GARDE_LOG_ISSUE_UNSUPPORTED_VERSION = 2,
    GARDE_LOG_ISSUE_INVALID_ID = 3,
    GARDE_LOG_ISSUE_DUPLICATE_ID = 4,
    GARDE_LOG_ISSUE_NON_MONOTONIC_ID = 5,
    GARDE_LOG_ISSUE_PARTIAL_LAST_RECORD = 6,
    GARDE_LOG_ISSUE_INVALID_LENGTH = 7,
    GARDE_LOG_ISSUE_CRC_MISMATCH = 8,
    GARDE_LOG_ISSUE_INDEX_CORRUPT = 9,
    GARDE_LOG_ISSUE_INDEX_OUT_OF_SYNC = 10
} garde_log_issue_kind;

typedef struct garde_log_record {
    int64_t id;
    int64_t timestamp_millis;
    int32_t type;
    int32_t flags;
    uint8_t* payload;
    size_t payload_len;
} garde_log_record;

typedef struct garde_log_verify_result {
    int ok;
    garde_log_issue_kind issue_kind;
    uint64_t record_count;
    uint64_t index_entry_count;
    int issue_count;
    char message[256];
} garde_log_verify_result;

typedef struct garde_log_reader garde_log_reader;

/* Opens and fully validates the GLOG stream. The returned handle owns a FILE. */
GARDE_LOG_API garde_log_status garde_log_open(const char* path, garde_log_reader** out_reader);

#if defined(_WIN32)
/* Opens a Windows Unicode path without conversion through the active code page. */
GARDE_LOG_API garde_log_status garde_log_open_w(const wchar_t* path, garde_log_reader** out_reader);
#endif

/* Releases a reader. Passing NULL is allowed. */
GARDE_LOG_API void garde_log_close(garde_log_reader* reader);

GARDE_LOG_API uint64_t garde_log_record_count(const garde_log_reader* reader);
GARDE_LOG_API const char* garde_log_reader_error(const garde_log_reader* reader);

/* Allocates out_record->payload on success. Release it with garde_log_record_free. */
GARDE_LOG_API garde_log_status garde_log_read_by_id(
    garde_log_reader* reader,
    int64_t id,
    garde_log_record* out_record,
    int* out_found
);

GARDE_LOG_API garde_log_status garde_log_read_last(
    garde_log_reader* reader,
    size_t limit,
    garde_log_record** out_records,
    size_t* out_count
);

GARDE_LOG_API garde_log_status garde_log_read_range(
    garde_log_reader* reader,
    int64_t start_id,
    size_t limit,
    garde_log_record** out_records,
    size_t* out_count
);

GARDE_LOG_API void garde_log_record_free(garde_log_record* record);
GARDE_LOG_API void garde_log_records_free(garde_log_record* records, size_t count);

GARDE_LOG_API garde_log_status garde_log_verify_store(
    const char* glog_path,
    const char* gidx_path,
    garde_log_verify_result* out_result
);

GARDE_LOG_API garde_log_status garde_log_verify_file(
    const char* path,
    garde_log_verify_result* out_result
);

GARDE_LOG_API garde_log_status garde_log_read_magic(const char* path, char out_magic[5]);
GARDE_LOG_API const char* garde_log_status_name(garde_log_status status);
GARDE_LOG_API const char* garde_log_issue_kind_name(garde_log_issue_kind kind);

#ifdef __cplusplus
}
#endif

#endif
