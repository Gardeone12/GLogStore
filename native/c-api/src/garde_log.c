 #include "gardelogstore/garde_log.h"

#include <limits.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define GARDE_LOG_HEADER_SIZE 8
#define GARDE_LOG_INDEX_ENTRY_SIZE 36
#define GARDE_LOG_MIN_STORED_SIZE 32
#define GARDE_LOG_MAX_PAYLOAD (256U * 1024U * 1024U)

#if defined(_WIN32)
#define garde_fseek _fseeki64
#define garde_ftell _ftelli64
#else
#define garde_fseek fseeko
#define garde_ftell ftello
#endif

typedef struct garde_log_meta {
    int64_t id;
    int64_t timestamp_millis;
    int32_t type;
    int32_t flags;
    int64_t offset;
    int32_t length;
} garde_log_meta;

struct garde_log_reader {
    FILE* file;
    int64_t file_size;
    garde_log_meta* metadata;
    size_t count;
    garde_log_issue_kind last_issue;
    char last_error[256];
};

static garde_log_status reader_failure(
    garde_log_reader* reader,
    garde_log_status status,
    garde_log_issue_kind issue,
    const char* message
) {
    if (reader != NULL) {
        reader->last_issue = issue;
        (void)snprintf(reader->last_error, sizeof(reader->last_error), "%s", message);
    }
    return status;
}

static void clear_reader_error(garde_log_reader* reader) {
    if (reader != NULL) {
        reader->last_issue = GARDE_LOG_ISSUE_NONE;
        reader->last_error[0] = '\0';
    }
}

static uint32_t read_u32_be(const uint8_t* bytes) {
    return ((uint32_t)bytes[0] << 24U) |
        ((uint32_t)bytes[1] << 16U) |
        ((uint32_t)bytes[2] << 8U) |
        (uint32_t)bytes[3];
}

static uint64_t read_u64_be(const uint8_t* bytes) {
    return ((uint64_t)read_u32_be(bytes) << 32U) | read_u32_be(bytes + 4);
}

static int32_t read_i32_be(const uint8_t* bytes) {
    uint32_t bits = read_u32_be(bytes);
    int32_t value;
    memcpy(&value, &bits, sizeof(value));
    return value;
}

static int64_t read_i64_be(const uint8_t* bytes) {
    uint64_t bits = read_u64_be(bytes);
    int64_t value;
    memcpy(&value, &bits, sizeof(value));
    return value;
}

static uint32_t garde_crc32(const uint8_t* bytes, size_t length) {
    uint32_t crc = UINT32_MAX;
    size_t index;
    for (index = 0; index < length; ++index) {
        unsigned int bit;
        crc ^= bytes[index];
        for (bit = 0; bit < 8U; ++bit) {
            uint32_t mask = (uint32_t)(0U - (crc & 1U));
            crc = (crc >> 1U) ^ (UINT32_C(0xedb88320) & mask);
        }
    }
    return ~crc;
}

static void set_message(garde_log_verify_result* result, const char* message) {
    if (result == NULL) {
        return;
    }
    if (message == NULL) {
        result->message[0] = '\0';
        return;
    }
    (void)snprintf(result->message, sizeof(result->message), "%s", message);
}

static void reset_result(garde_log_verify_result* result) {
    result->ok = 0;
    result->issue_kind = GARDE_LOG_ISSUE_NONE;
    result->record_count = 0;
    result->index_entry_count = 0;
    result->issue_count = 0;
    result->message[0] = '\0';
}

static garde_log_status file_size(FILE* file, int64_t* out_size) {
    int64_t current;
    if (garde_fseek(file, 0, SEEK_CUR) != 0) {
        return GARDE_LOG_IO_ERROR;
    }
    current = (int64_t)garde_ftell(file);
    if (current < 0 || garde_fseek(file, 0, SEEK_END) != 0) {
        return GARDE_LOG_IO_ERROR;
    }
    *out_size = (int64_t)garde_ftell(file);
    if (*out_size < 0 || garde_fseek(file, current, SEEK_SET) != 0) {
        return GARDE_LOG_IO_ERROR;
    }
    return GARDE_LOG_OK;
}

static garde_log_status validate_header(
    FILE* file,
    const char expected[4],
    garde_log_issue_kind* out_issue
) {
    uint8_t header[GARDE_LOG_HEADER_SIZE];
    if (out_issue != NULL) {
        *out_issue = GARDE_LOG_ISSUE_NONE;
    }
    if (garde_fseek(file, 0, SEEK_SET) != 0 ||
        fread(header, 1, sizeof(header), file) != sizeof(header)) {
        if (out_issue != NULL) {
            *out_issue = GARDE_LOG_ISSUE_INVALID_MAGIC;
        }
        return GARDE_LOG_CORRUPT;
    }
    if (memcmp(header, expected, 4) != 0) {
        if (out_issue != NULL) {
            *out_issue = GARDE_LOG_ISSUE_INVALID_MAGIC;
        }
        return GARDE_LOG_BAD_MAGIC;
    }
    if (read_i32_be(header + 4) != 1) {
        if (out_issue != NULL) {
            *out_issue = GARDE_LOG_ISSUE_UNSUPPORTED_VERSION;
        }
        return GARDE_LOG_UNSUPPORTED;
    }
    return GARDE_LOG_OK;
}

static garde_log_status read_record(
    garde_log_reader* reader,
    int64_t offset,
    garde_log_record* out_record,
    garde_log_meta* out_meta
) {
    uint8_t length_bytes[4];
    uint8_t* body = NULL;
    int32_t stored_length;
    int32_t payload_length;
    int64_t total_length;
    uint32_t expected_crc;
    garde_log_status status = GARDE_LOG_CORRUPT;

    if (offset < GARDE_LOG_HEADER_SIZE || offset > reader->file_size - 4 ||
        garde_fseek(reader->file, offset, SEEK_SET) != 0) {
        return reader_failure(
            reader,
            GARDE_LOG_CORRUPT,
            GARDE_LOG_ISSUE_PARTIAL_LAST_RECORD,
            "Record offset is outside the GLOG file."
        );
    }
    if (fread(length_bytes, 1, sizeof(length_bytes), reader->file) != sizeof(length_bytes)) {
        return reader_failure(
            reader,
            GARDE_LOG_CORRUPT,
            GARDE_LOG_ISSUE_PARTIAL_LAST_RECORD,
            "Could not read the complete record length."
        );
    }
    stored_length = read_i32_be(length_bytes);
    if (stored_length < GARDE_LOG_MIN_STORED_SIZE ||
        (uint32_t)stored_length > GARDE_LOG_MAX_PAYLOAD + GARDE_LOG_MIN_STORED_SIZE) {
        return reader_failure(
            reader,
            GARDE_LOG_CORRUPT,
            GARDE_LOG_ISSUE_INVALID_LENGTH,
            "Stored record length is invalid."
        );
    }
    total_length = (int64_t)stored_length + 4;
    if (offset > reader->file_size - total_length) {
        return reader_failure(
            reader,
            GARDE_LOG_CORRUPT,
            GARDE_LOG_ISSUE_PARTIAL_LAST_RECORD,
            "Record extends beyond the GLOG file."
        );
    }
    body = (uint8_t*)malloc((size_t)stored_length);
    if (body == NULL) {
        return reader_failure(
            reader,
            GARDE_LOG_OUT_OF_MEMORY,
            GARDE_LOG_ISSUE_NONE,
            "Could not allocate the record body."
        );
    }
    if (fread(body, 1, (size_t)stored_length, reader->file) != (size_t)stored_length) {
        status = GARDE_LOG_IO_ERROR;
        goto cleanup;
    }
    payload_length = read_i32_be(body + 24);
    if (read_i64_be(body) <= 0) {
        (void)reader_failure(reader, GARDE_LOG_CORRUPT, GARDE_LOG_ISSUE_INVALID_ID, "Record id is not positive.");
        goto cleanup;
    }
    if (payload_length < 0 || (uint32_t)payload_length > GARDE_LOG_MAX_PAYLOAD ||
        stored_length != payload_length + GARDE_LOG_MIN_STORED_SIZE) {
        (void)reader_failure(
            reader,
            GARDE_LOG_CORRUPT,
            GARDE_LOG_ISSUE_INVALID_LENGTH,
            "Payload length does not match the stored record length."
        );
        goto cleanup;
    }
    expected_crc = read_u32_be(body + stored_length - 4);
    if (garde_crc32(body, (size_t)stored_length - 4U) != expected_crc) {
        (void)reader_failure(reader, GARDE_LOG_CORRUPT, GARDE_LOG_ISSUE_CRC_MISMATCH, "Record CRC32 does not match.");
        goto cleanup;
    }

    if (out_meta != NULL) {
        out_meta->id = read_i64_be(body);
        out_meta->timestamp_millis = read_i64_be(body + 8);
        out_meta->type = read_i32_be(body + 16);
        out_meta->flags = read_i32_be(body + 20);
        out_meta->offset = offset;
        out_meta->length = (int32_t)total_length;
    }
    if (out_record != NULL) {
        out_record->id = read_i64_be(body);
        out_record->timestamp_millis = read_i64_be(body + 8);
        out_record->type = read_i32_be(body + 16);
        out_record->flags = read_i32_be(body + 20);
        out_record->payload_len = (size_t)payload_length;
        out_record->payload = NULL;
        if (payload_length > 0) {
            out_record->payload = (uint8_t*)malloc((size_t)payload_length);
            if (out_record->payload == NULL) {
                status = GARDE_LOG_OUT_OF_MEMORY;
                goto cleanup;
            }
            memcpy(out_record->payload, body + 28, (size_t)payload_length);
        }
    }
    status = GARDE_LOG_OK;

cleanup:
    if (status != GARDE_LOG_OK && out_record != NULL) {
        garde_log_record_free(out_record);
    }
    if (status == GARDE_LOG_OK) {
        clear_reader_error(reader);
    } else if (reader->last_error[0] == '\0') {
        (void)reader_failure(reader, status, GARDE_LOG_ISSUE_INVALID_LENGTH, "Record validation failed.");
    }
    free(body);
    return status;
}

static garde_log_status open_file(
    FILE* file,
    garde_log_reader** out_reader,
    garde_log_issue_kind* out_issue
) {
    garde_log_reader* reader;
    garde_log_status status;
    int64_t offset;
    int64_t previous_id = 0;
    size_t capacity = 0;

    if (file == NULL || out_reader == NULL) {
        return GARDE_LOG_INVALID_ARGUMENT;
    }
    *out_reader = NULL;
    if (out_issue != NULL) {
        *out_issue = GARDE_LOG_ISSUE_NONE;
    }
    reader = (garde_log_reader*)calloc(1, sizeof(*reader));
    if (reader == NULL) {
        (void)fclose(file);
        return GARDE_LOG_OUT_OF_MEMORY;
    }
    reader->file = file;
    status = validate_header(reader->file, "GLOG", &reader->last_issue);
    if (status != GARDE_LOG_OK) {
        if (out_issue != NULL) {
            *out_issue = reader->last_issue;
        }
        garde_log_close(reader);
        return status;
    }
    status = file_size(reader->file, &reader->file_size);
    if (status != GARDE_LOG_OK) {
        garde_log_close(reader);
        return status;
    }

    offset = GARDE_LOG_HEADER_SIZE;
    while (offset < reader->file_size) {
        garde_log_meta meta;
        garde_log_meta* grown;
        status = read_record(reader, offset, NULL, &meta);
        if (status != GARDE_LOG_OK) {
            if (out_issue != NULL) {
                *out_issue = reader->last_issue;
            }
            garde_log_close(reader);
            return status;
        }
        if (meta.id <= previous_id) {
            if (out_issue != NULL) {
                *out_issue = meta.id == previous_id ?
                    GARDE_LOG_ISSUE_DUPLICATE_ID : GARDE_LOG_ISSUE_NON_MONOTONIC_ID;
            }
            garde_log_close(reader);
            return GARDE_LOG_CORRUPT;
        }
        if (reader->count == capacity) {
            size_t new_capacity = capacity == 0 ? 64U : capacity * 2U;
            if (new_capacity < capacity || new_capacity > SIZE_MAX / sizeof(*grown)) {
                garde_log_close(reader);
                return GARDE_LOG_OUT_OF_MEMORY;
            }
            grown = (garde_log_meta*)realloc(reader->metadata, new_capacity * sizeof(*grown));
            if (grown == NULL) {
                garde_log_close(reader);
                return GARDE_LOG_OUT_OF_MEMORY;
            }
            reader->metadata = grown;
            capacity = new_capacity;
        }
        reader->metadata[reader->count++] = meta;
        previous_id = meta.id;
        if (offset > INT64_MAX - meta.length) {
            garde_log_close(reader);
            return GARDE_LOG_CORRUPT;
        }
        offset += meta.length;
    }
    *out_reader = reader;
    return GARDE_LOG_OK;
}

garde_log_status garde_log_open(const char* path, garde_log_reader** out_reader) {
    FILE* file;
    if (path == NULL || path[0] == '\0' || out_reader == NULL) {
        return GARDE_LOG_INVALID_ARGUMENT;
    }
    *out_reader = NULL;
    file = fopen(path, "rb");
    if (file == NULL) {
        return GARDE_LOG_IO_ERROR;
    }
    return open_file(file, out_reader, NULL);
}

#if defined(_WIN32)
garde_log_status garde_log_open_w(const wchar_t* path, garde_log_reader** out_reader) {
    FILE* file;
    if (path == NULL || path[0] == L'\0' || out_reader == NULL) {
        return GARDE_LOG_INVALID_ARGUMENT;
    }
    *out_reader = NULL;
    file = _wfopen(path, L"rb");
    if (file == NULL) {
        return GARDE_LOG_IO_ERROR;
    }
    return open_file(file, out_reader, NULL);
}
#endif

void garde_log_close(garde_log_reader* reader) {
    if (reader == NULL) {
        return;
    }
    if (reader->file != NULL) {
        (void)fclose(reader->file);
    }
    free(reader->metadata);
    free(reader);
}

uint64_t garde_log_record_count(const garde_log_reader* reader) {
    return reader == NULL ? 0 : (uint64_t)reader->count;
}

const char* garde_log_reader_error(const garde_log_reader* reader) {
    if (reader == NULL) {
        return "Reader is NULL.";
    }
    return reader->last_error;
}

garde_log_status garde_log_read_by_id(
    garde_log_reader* reader,
    int64_t id,
    garde_log_record* out_record,
    int* out_found
) {
    size_t low = 0;
    size_t high;
    if (reader == NULL || id <= 0 || out_record == NULL || out_found == NULL) {
        return GARDE_LOG_INVALID_ARGUMENT;
    }
    memset(out_record, 0, sizeof(*out_record));
    *out_found = 0;
    clear_reader_error(reader);
    high = reader->count;
    while (low < high) {
        size_t middle = low + (high - low) / 2U;
        if (reader->metadata[middle].id < id) {
            low = middle + 1U;
        } else {
            high = middle;
        }
    }
    if (low >= reader->count || reader->metadata[low].id != id) {
        return GARDE_LOG_OK;
    }
    {
        garde_log_status status = read_record(reader, reader->metadata[low].offset, out_record, NULL);
        if (status == GARDE_LOG_OK) {
            *out_found = 1;
        }
        return status;
    }
}

static garde_log_status read_slice(
    garde_log_reader* reader,
    size_t start,
    size_t count,
    garde_log_record** out_records,
    size_t* out_count
) {
    garde_log_record* records;
    size_t index;
    if (count == 0) {
        *out_records = NULL;
        *out_count = 0;
        return GARDE_LOG_OK;
    }
    if (count > SIZE_MAX / sizeof(*records)) {
        return GARDE_LOG_OUT_OF_MEMORY;
    }
    records = (garde_log_record*)calloc(count, sizeof(*records));
    if (records == NULL) {
        return GARDE_LOG_OUT_OF_MEMORY;
    }
    for (index = 0; index < count; ++index) {
        garde_log_status status = read_record(
            reader,
            reader->metadata[start + index].offset,
            &records[index],
            NULL
        );
        if (status != GARDE_LOG_OK) {
            garde_log_records_free(records, count);
            return status;
        }
    }
    *out_records = records;
    *out_count = count;
    return GARDE_LOG_OK;
}

garde_log_status garde_log_read_last(
    garde_log_reader* reader,
    size_t limit,
    garde_log_record** out_records,
    size_t* out_count
) {
    size_t count;
    if (reader == NULL || out_records == NULL || out_count == NULL) {
        return GARDE_LOG_INVALID_ARGUMENT;
    }
    count = limit < reader->count ? limit : reader->count;
    return read_slice(reader, reader->count - count, count, out_records, out_count);
}

garde_log_status garde_log_read_range(
    garde_log_reader* reader,
    int64_t start_id,
    size_t limit,
    garde_log_record** out_records,
    size_t* out_count
) {
    size_t low = 0;
    size_t high;
    size_t count;
    if (reader == NULL || start_id <= 0 || out_records == NULL || out_count == NULL) {
        return GARDE_LOG_INVALID_ARGUMENT;
    }
    high = reader->count;
    while (low < high) {
        size_t middle = low + (high - low) / 2U;
        if (reader->metadata[middle].id < start_id) {
            low = middle + 1U;
        } else {
            high = middle;
        }
    }
    count = reader->count - low;
    if (count > limit) {
        count = limit;
    }
    return read_slice(reader, low, count, out_records, out_count);
}

void garde_log_record_free(garde_log_record* record) {
    if (record == NULL) {
        return;
    }
    free(record->payload);
    memset(record, 0, sizeof(*record));
}

void garde_log_records_free(garde_log_record* records, size_t count) {
    size_t index;
    if (records == NULL) {
        return;
    }
    for (index = 0; index < count; ++index) {
        garde_log_record_free(&records[index]);
    }
    free(records);
}

static int metadata_equal(const garde_log_meta* left, const garde_log_meta* right) {
    return left->id == right->id &&
        left->timestamp_millis == right->timestamp_millis &&
        left->type == right->type && left->flags == right->flags &&
        left->offset == right->offset && left->length == right->length;
}

static garde_log_status validate_index_stream(
    FILE* index,
    int64_t index_size,
    uint64_t* out_count,
    char* error,
    size_t error_size
) {
    uint64_t count;
    uint64_t ordinal;
    int64_t previous_id = 0;
    int64_t expected_offset = GARDE_LOG_HEADER_SIZE;
    uint8_t bytes[GARDE_LOG_INDEX_ENTRY_SIZE];

    if (index_size < GARDE_LOG_HEADER_SIZE ||
        (index_size - GARDE_LOG_HEADER_SIZE) % GARDE_LOG_INDEX_ENTRY_SIZE != 0) {
        (void)snprintf(error, error_size, "%s", "GIDX has trailing or incomplete bytes.");
        return GARDE_LOG_CORRUPT;
    }
    count = (uint64_t)(index_size - GARDE_LOG_HEADER_SIZE) / GARDE_LOG_INDEX_ENTRY_SIZE;
    if (garde_fseek(index, GARDE_LOG_HEADER_SIZE, SEEK_SET) != 0) {
        (void)snprintf(error, error_size, "%s", "Could not seek to the first GIDX entry.");
        return GARDE_LOG_IO_ERROR;
    }
    for (ordinal = 0; ordinal < count; ++ordinal) {
        int64_t id;
        int64_t offset;
        int32_t length;
        if (fread(bytes, 1, sizeof(bytes), index) != sizeof(bytes)) {
            (void)snprintf(error, error_size, "%s", "Could not read a complete GIDX entry.");
            return GARDE_LOG_IO_ERROR;
        }
        id = read_i64_be(bytes);
        offset = read_i64_be(bytes + 24);
        length = read_i32_be(bytes + 32);
        if (id <= previous_id) {
            (void)snprintf(error, error_size, "%s", "GIDX ids are not strictly increasing.");
            return GARDE_LOG_CORRUPT;
        }
        if (offset != expected_offset) {
            (void)snprintf(error, error_size, "%s", "GIDX offsets overlap or leave a gap.");
            return GARDE_LOG_CORRUPT;
        }
        if (length < GARDE_LOG_MIN_STORED_SIZE + 4 ||
            (uint32_t)length > GARDE_LOG_MAX_PAYLOAD + GARDE_LOG_MIN_STORED_SIZE + 4U ||
            offset > INT64_MAX - length) {
            (void)snprintf(error, error_size, "%s", "GIDX record length or end offset is invalid.");
            return GARDE_LOG_CORRUPT;
        }
        previous_id = id;
        expected_offset = offset + length;
    }
    *out_count = count;
    error[0] = '\0';
    return GARDE_LOG_OK;
}

garde_log_status garde_log_verify_store(
    const char* glog_path,
    const char* gidx_path,
    garde_log_verify_result* out_result
) {
    garde_log_reader* reader = NULL;
    FILE* index = NULL;
    garde_log_status status;
    int64_t index_size;
    uint64_t count;
    uint64_t ordinal;
    uint8_t bytes[GARDE_LOG_INDEX_ENTRY_SIZE];
    char index_error[256] = {0};

    if (out_result == NULL || glog_path == NULL || gidx_path == NULL) {
        return GARDE_LOG_INVALID_ARGUMENT;
    }
    reset_result(out_result);
    {
        FILE* log = fopen(glog_path, "rb");
        if (log == NULL) {
            out_result->issue_count = 1;
            set_message(out_result, "Could not open GLOG.");
            return GARDE_LOG_IO_ERROR;
        }
        status = open_file(log, &reader, &out_result->issue_kind);
    }
    if (status != GARDE_LOG_OK) {
        out_result->issue_count = 1;
        set_message(out_result, "GLOG validation failed.");
        return status;
    }
    index = fopen(gidx_path, "rb");
    if (index == NULL) {
        status = GARDE_LOG_IO_ERROR;
        set_message(out_result, "Could not open GIDX.");
        goto cleanup;
    }
    status = validate_header(index, "GIDX", NULL);
    if (status != GARDE_LOG_OK || file_size(index, &index_size) != GARDE_LOG_OK) {
        out_result->issue_kind = GARDE_LOG_ISSUE_INDEX_CORRUPT;
        set_message(out_result, "GIDX validation failed.");
        goto cleanup;
    }
    status = validate_index_stream(index, index_size, &count, index_error, sizeof(index_error));
    if (status != GARDE_LOG_OK) {
        out_result->issue_kind = GARDE_LOG_ISSUE_INDEX_CORRUPT;
        set_message(out_result, index_error);
        goto cleanup;
    }
    out_result->record_count = (uint64_t)reader->count;
    out_result->index_entry_count = count;
    if (count != (uint64_t)reader->count) {
        status = GARDE_LOG_CORRUPT;
        out_result->issue_kind = GARDE_LOG_ISSUE_INDEX_OUT_OF_SYNC;
        set_message(out_result, "Data and index counts differ.");
        goto cleanup;
    }
    if (garde_fseek(index, GARDE_LOG_HEADER_SIZE, SEEK_SET) != 0) {
        status = GARDE_LOG_IO_ERROR;
        out_result->issue_kind = GARDE_LOG_ISSUE_INDEX_CORRUPT;
        set_message(out_result, "Could not seek to the first GIDX entry.");
        goto cleanup;
    }
    for (ordinal = 0; ordinal < count; ++ordinal) {
        garde_log_meta meta;
        if (fread(bytes, 1, sizeof(bytes), index) != sizeof(bytes)) {
            status = GARDE_LOG_IO_ERROR;
            set_message(out_result, "Could not read GIDX entry.");
            goto cleanup;
        }
        meta.id = read_i64_be(bytes);
        meta.timestamp_millis = read_i64_be(bytes + 8);
        meta.type = read_i32_be(bytes + 16);
        meta.flags = read_i32_be(bytes + 20);
        meta.offset = read_i64_be(bytes + 24);
        meta.length = read_i32_be(bytes + 32);
        if (!metadata_equal(&meta, &reader->metadata[(size_t)ordinal])) {
            status = GARDE_LOG_CORRUPT;
            out_result->issue_kind = GARDE_LOG_ISSUE_INDEX_OUT_OF_SYNC;
            set_message(out_result, "GIDX entry does not match GLOG.");
            goto cleanup;
        }
    }
    out_result->ok = 1;
    set_message(out_result, "Data and index are valid format-v1 files.");
    status = GARDE_LOG_OK;

cleanup:
    if (status != GARDE_LOG_OK) {
        out_result->issue_count = 1;
    }
    if (index != NULL) {
        (void)fclose(index);
    }
    garde_log_close(reader);
    return status;
}

garde_log_status garde_log_read_magic(const char* path, char out_magic[5]) {
    FILE* file;
    if (path == NULL || path[0] == '\0' || out_magic == NULL) {
        return GARDE_LOG_INVALID_ARGUMENT;
    }
    out_magic[0] = '\0';
    file = fopen(path, "rb");
    if (file == NULL) {
        return GARDE_LOG_IO_ERROR;
    }
    if (fread(out_magic, 1, 4, file) != 4) {
        (void)fclose(file);
        return GARDE_LOG_IO_ERROR;
    }
    (void)fclose(file);
    out_magic[4] = '\0';
    return GARDE_LOG_OK;
}

garde_log_status garde_log_verify_file(const char* path, garde_log_verify_result* out_result) {
    char magic[5];
    garde_log_status status;
    if (out_result == NULL) {
        return GARDE_LOG_INVALID_ARGUMENT;
    }
    reset_result(out_result);
    status = garde_log_read_magic(path, magic);
    if (status != GARDE_LOG_OK) {
        out_result->issue_count = 1;
        set_message(out_result, "Could not read file magic.");
        return status;
    }
    if (strcmp(magic, "GLOG") == 0) {
        garde_log_reader* reader = NULL;
        FILE* file = fopen(path, "rb");
        if (file == NULL) {
            status = GARDE_LOG_IO_ERROR;
        } else {
            status = open_file(file, &reader, &out_result->issue_kind);
        }
        if (status == GARDE_LOG_OK) {
            out_result->record_count = (uint64_t)reader->count;
            out_result->ok = 1;
            set_message(out_result, "GLOG is valid.");
        }
        garde_log_close(reader);
    } else if (strcmp(magic, "GIDX") == 0) {
        FILE* file = fopen(path, "rb");
        int64_t size = 0;
        uint64_t count = 0;
        char error[256] = {0};
        if (file == NULL) {
            status = GARDE_LOG_IO_ERROR;
        } else {
            status = validate_header(file, "GIDX", NULL);
            if (status == GARDE_LOG_OK) {
                status = file_size(file, &size);
            }
            if (status == GARDE_LOG_OK) {
                status = validate_index_stream(file, size, &count, error, sizeof(error));
            }
            (void)fclose(file);
        }
        if (status == GARDE_LOG_OK) {
            out_result->index_entry_count = count;
            out_result->ok = 1;
            set_message(out_result, "GIDX structure is valid.");
        } else if (file != NULL && error[0] != '\0') {
            out_result->issue_kind = GARDE_LOG_ISSUE_INDEX_CORRUPT;
            set_message(out_result, error);
        }
    } else {
        status = GARDE_LOG_BAD_MAGIC;
    }
    if (status != GARDE_LOG_OK) {
        out_result->issue_count = 1;
        if (out_result->message[0] == '\0') {
            set_message(out_result, "File validation failed.");
        }
    }
    return status;
}

const char* garde_log_status_name(garde_log_status status) {
    switch (status) {
        case GARDE_LOG_OK: return "GARDE_LOG_OK";
        case GARDE_LOG_ERROR: return "GARDE_LOG_ERROR";
        case GARDE_LOG_INVALID_ARGUMENT: return "GARDE_LOG_INVALID_ARGUMENT";
        case GARDE_LOG_IO_ERROR: return "GARDE_LOG_IO_ERROR";
        case GARDE_LOG_BAD_MAGIC: return "GARDE_LOG_BAD_MAGIC";
        case GARDE_LOG_UNSUPPORTED: return "GARDE_LOG_UNSUPPORTED";
        case GARDE_LOG_CORRUPT: return "GARDE_LOG_CORRUPT";
        case GARDE_LOG_OUT_OF_MEMORY: return "GARDE_LOG_OUT_OF_MEMORY";
        default: return "GARDE_LOG_UNKNOWN_STATUS";
    }
}

const char* garde_log_issue_kind_name(garde_log_issue_kind kind) {
    switch (kind) {
        case GARDE_LOG_ISSUE_NONE: return "NONE";
        case GARDE_LOG_ISSUE_INVALID_MAGIC: return "INVALID_MAGIC";
        case GARDE_LOG_ISSUE_UNSUPPORTED_VERSION: return "UNSUPPORTED_VERSION";
        case GARDE_LOG_ISSUE_INVALID_ID: return "INVALID_ID";
        case GARDE_LOG_ISSUE_DUPLICATE_ID: return "DUPLICATE_ID";
        case GARDE_LOG_ISSUE_NON_MONOTONIC_ID: return "NON_MONOTONIC_ID";
        case GARDE_LOG_ISSUE_PARTIAL_LAST_RECORD: return "PARTIAL_LAST_RECORD";
        case GARDE_LOG_ISSUE_INVALID_LENGTH: return "INVALID_LENGTH";
        case GARDE_LOG_ISSUE_CRC_MISMATCH: return "CRC_MISMATCH";
        case GARDE_LOG_ISSUE_INDEX_CORRUPT: return "INDEX_CORRUPT";
        case GARDE_LOG_ISSUE_INDEX_OUT_OF_SYNC: return "INDEX_OUT_OF_SYNC";
        default: return "UNKNOWN";
    }
}
