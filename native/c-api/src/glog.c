 #include "glog/glog.h"

#include <limits.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define GLOG_HEADER_SIZE 8
#define GLOG_INDEX_ENTRY_SIZE 36
#define GLOG_MIN_STORED_SIZE 32
#define GLOG_MAX_PAYLOAD (256U * 1024U * 1024U)

#if defined(_WIN32)
#define glog_fseek _fseeki64
#define glog_ftell _ftelli64
#else
#define glog_fseek fseeko
#define glog_ftell ftello
#endif

typedef struct glog_meta {
    int64_t id;
    int64_t timestamp_millis;
    int32_t type;
    int32_t flags;
    int64_t offset;
    int32_t length;
} glog_meta;

struct glog_reader {
    FILE* file;
    int64_t file_size;
    glog_meta* metadata;
    size_t count;
    glog_issue_kind last_issue;
    char last_error[256];
};

static glog_status reader_failure(
    glog_reader* reader,
    glog_status status,
    glog_issue_kind issue,
    const char* message
) {
    if (reader != NULL) {
        reader->last_issue = issue;
        (void)snprintf(reader->last_error, sizeof(reader->last_error), "%s", message);
    }
    return status;
}

static void clear_reader_error(glog_reader* reader) {
    if (reader != NULL) {
        reader->last_issue = GLOG_ISSUE_NONE;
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

static uint32_t glog_crc32(const uint8_t* bytes, size_t length) {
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

static void set_message(glog_verify_result* result, const char* message) {
    if (result == NULL) {
        return;
    }
    if (message == NULL) {
        result->message[0] = '\0';
        return;
    }
    (void)snprintf(result->message, sizeof(result->message), "%s", message);
}

static void reset_result(glog_verify_result* result) {
    result->ok = 0;
    result->issue_kind = GLOG_ISSUE_NONE;
    result->record_count = 0;
    result->index_entry_count = 0;
    result->issue_count = 0;
    result->message[0] = '\0';
}

static glog_status file_size(FILE* file, int64_t* out_size) {
    int64_t current;
    if (glog_fseek(file, 0, SEEK_CUR) != 0) {
        return GLOG_IO_ERROR;
    }
    current = (int64_t)glog_ftell(file);
    if (current < 0 || glog_fseek(file, 0, SEEK_END) != 0) {
        return GLOG_IO_ERROR;
    }
    *out_size = (int64_t)glog_ftell(file);
    if (*out_size < 0 || glog_fseek(file, current, SEEK_SET) != 0) {
        return GLOG_IO_ERROR;
    }
    return GLOG_OK;
}

static glog_status validate_header(
    FILE* file,
    const char expected[4],
    glog_issue_kind* out_issue
) {
    uint8_t header[GLOG_HEADER_SIZE];
    if (out_issue != NULL) {
        *out_issue = GLOG_ISSUE_NONE;
    }
    if (glog_fseek(file, 0, SEEK_SET) != 0 ||
        fread(header, 1, sizeof(header), file) != sizeof(header)) {
        if (out_issue != NULL) {
            *out_issue = GLOG_ISSUE_INVALID_MAGIC;
        }
        return GLOG_CORRUPT;
    }
    if (memcmp(header, expected, 4) != 0) {
        if (out_issue != NULL) {
            *out_issue = GLOG_ISSUE_INVALID_MAGIC;
        }
        return GLOG_BAD_MAGIC;
    }
    if (read_i32_be(header + 4) != 1) {
        if (out_issue != NULL) {
            *out_issue = GLOG_ISSUE_UNSUPPORTED_VERSION;
        }
        return GLOG_UNSUPPORTED;
    }
    return GLOG_OK;
}

static glog_status read_record(
    glog_reader* reader,
    int64_t offset,
    glog_record* out_record,
    glog_meta* out_meta
) {
    uint8_t length_bytes[4];
    uint8_t* body = NULL;
    int32_t stored_length;
    int32_t payload_length;
    int64_t total_length;
    uint32_t expected_crc;
    glog_status status = GLOG_CORRUPT;

    if (offset < GLOG_HEADER_SIZE || offset > reader->file_size - 4 ||
        glog_fseek(reader->file, offset, SEEK_SET) != 0) {
        return reader_failure(
            reader,
            GLOG_CORRUPT,
            GLOG_ISSUE_PARTIAL_LAST_RECORD,
            "Record offset is outside the GLOG file."
        );
    }
    if (fread(length_bytes, 1, sizeof(length_bytes), reader->file) != sizeof(length_bytes)) {
        return reader_failure(
            reader,
            GLOG_CORRUPT,
            GLOG_ISSUE_PARTIAL_LAST_RECORD,
            "Could not read the complete record length."
        );
    }
    stored_length = read_i32_be(length_bytes);
    if (stored_length < GLOG_MIN_STORED_SIZE ||
        (uint32_t)stored_length > GLOG_MAX_PAYLOAD + GLOG_MIN_STORED_SIZE) {
        return reader_failure(
            reader,
            GLOG_CORRUPT,
            GLOG_ISSUE_INVALID_LENGTH,
            "Stored record length is invalid."
        );
    }
    total_length = (int64_t)stored_length + 4;
    if (offset > reader->file_size - total_length) {
        return reader_failure(
            reader,
            GLOG_CORRUPT,
            GLOG_ISSUE_PARTIAL_LAST_RECORD,
            "Record extends beyond the GLOG file."
        );
    }
    body = (uint8_t*)malloc((size_t)stored_length);
    if (body == NULL) {
        return reader_failure(
            reader,
            GLOG_OUT_OF_MEMORY,
            GLOG_ISSUE_NONE,
            "Could not allocate the record body."
        );
    }
    if (fread(body, 1, (size_t)stored_length, reader->file) != (size_t)stored_length) {
        status = GLOG_IO_ERROR;
        goto cleanup;
    }
    payload_length = read_i32_be(body + 24);
    if (read_i64_be(body) <= 0) {
        (void)reader_failure(reader, GLOG_CORRUPT, GLOG_ISSUE_INVALID_ID, "Record id is not positive.");
        goto cleanup;
    }
    if (payload_length < 0 || (uint32_t)payload_length > GLOG_MAX_PAYLOAD ||
        stored_length != payload_length + GLOG_MIN_STORED_SIZE) {
        (void)reader_failure(
            reader,
            GLOG_CORRUPT,
            GLOG_ISSUE_INVALID_LENGTH,
            "Payload length does not match the stored record length."
        );
        goto cleanup;
    }
    expected_crc = read_u32_be(body + stored_length - 4);
    if (glog_crc32(body, (size_t)stored_length - 4U) != expected_crc) {
        (void)reader_failure(reader, GLOG_CORRUPT, GLOG_ISSUE_CRC_MISMATCH, "Record CRC32 does not match.");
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
                status = GLOG_OUT_OF_MEMORY;
                goto cleanup;
            }
            memcpy(out_record->payload, body + 28, (size_t)payload_length);
        }
    }
    status = GLOG_OK;

cleanup:
    if (status != GLOG_OK && out_record != NULL) {
        glog_record_free(out_record);
    }
    if (status == GLOG_OK) {
        clear_reader_error(reader);
    } else if (reader->last_error[0] == '\0') {
        (void)reader_failure(reader, status, GLOG_ISSUE_INVALID_LENGTH, "Record validation failed.");
    }
    free(body);
    return status;
}

static glog_status open_file(
    FILE* file,
    glog_reader** out_reader,
    glog_issue_kind* out_issue
) {
    glog_reader* reader;
    glog_status status;
    int64_t offset;
    int64_t previous_id = 0;
    size_t capacity = 0;

    if (file == NULL || out_reader == NULL) {
        return GLOG_INVALID_ARGUMENT;
    }
    *out_reader = NULL;
    if (out_issue != NULL) {
        *out_issue = GLOG_ISSUE_NONE;
    }
    reader = (glog_reader*)calloc(1, sizeof(*reader));
    if (reader == NULL) {
        (void)fclose(file);
        return GLOG_OUT_OF_MEMORY;
    }
    reader->file = file;
    status = validate_header(reader->file, "GLOG", &reader->last_issue);
    if (status != GLOG_OK) {
        if (out_issue != NULL) {
            *out_issue = reader->last_issue;
        }
        glog_close(reader);
        return status;
    }
    status = file_size(reader->file, &reader->file_size);
    if (status != GLOG_OK) {
        glog_close(reader);
        return status;
    }

    offset = GLOG_HEADER_SIZE;
    while (offset < reader->file_size) {
        glog_meta meta;
        glog_meta* grown;
        status = read_record(reader, offset, NULL, &meta);
        if (status != GLOG_OK) {
            if (out_issue != NULL) {
                *out_issue = reader->last_issue;
            }
            glog_close(reader);
            return status;
        }
        if (meta.id <= previous_id) {
            if (out_issue != NULL) {
                *out_issue = meta.id == previous_id ?
                    GLOG_ISSUE_DUPLICATE_ID : GLOG_ISSUE_NON_MONOTONIC_ID;
            }
            glog_close(reader);
            return GLOG_CORRUPT;
        }
        if (reader->count == capacity) {
            size_t new_capacity = capacity == 0 ? 64U : capacity * 2U;
            if (new_capacity < capacity || new_capacity > SIZE_MAX / sizeof(*grown)) {
                glog_close(reader);
                return GLOG_OUT_OF_MEMORY;
            }
            grown = (glog_meta*)realloc(reader->metadata, new_capacity * sizeof(*grown));
            if (grown == NULL) {
                glog_close(reader);
                return GLOG_OUT_OF_MEMORY;
            }
            reader->metadata = grown;
            capacity = new_capacity;
        }
        reader->metadata[reader->count++] = meta;
        previous_id = meta.id;
        if (offset > INT64_MAX - meta.length) {
            glog_close(reader);
            return GLOG_CORRUPT;
        }
        offset += meta.length;
    }
    *out_reader = reader;
    return GLOG_OK;
}

glog_status glog_open(const char* path, glog_reader** out_reader) {
    FILE* file;
    if (path == NULL || path[0] == '\0' || out_reader == NULL) {
        return GLOG_INVALID_ARGUMENT;
    }
    *out_reader = NULL;
    file = fopen(path, "rb");
    if (file == NULL) {
        return GLOG_IO_ERROR;
    }
    return open_file(file, out_reader, NULL);
}

#if defined(_WIN32)
glog_status glog_open_w(const wchar_t* path, glog_reader** out_reader) {
    FILE* file;
    if (path == NULL || path[0] == L'\0' || out_reader == NULL) {
        return GLOG_INVALID_ARGUMENT;
    }
    *out_reader = NULL;
    file = _wfopen(path, L"rb");
    if (file == NULL) {
        return GLOG_IO_ERROR;
    }
    return open_file(file, out_reader, NULL);
}
#endif

void glog_close(glog_reader* reader) {
    if (reader == NULL) {
        return;
    }
    if (reader->file != NULL) {
        (void)fclose(reader->file);
    }
    free(reader->metadata);
    free(reader);
}

uint64_t glog_record_count(const glog_reader* reader) {
    return reader == NULL ? 0 : (uint64_t)reader->count;
}

const char* glog_reader_error(const glog_reader* reader) {
    if (reader == NULL) {
        return "Reader is NULL.";
    }
    return reader->last_error;
}

glog_status glog_read_by_id(
    glog_reader* reader,
    int64_t id,
    glog_record* out_record,
    int* out_found
) {
    size_t low = 0;
    size_t high;
    if (reader == NULL || id <= 0 || out_record == NULL || out_found == NULL) {
        return GLOG_INVALID_ARGUMENT;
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
        return GLOG_OK;
    }
    {
        glog_status status = read_record(reader, reader->metadata[low].offset, out_record, NULL);
        if (status == GLOG_OK) {
            *out_found = 1;
        }
        return status;
    }
}

static glog_status read_slice(
    glog_reader* reader,
    size_t start,
    size_t count,
    glog_record** out_records,
    size_t* out_count
) {
    glog_record* records;
    size_t index;
    if (count == 0) {
        *out_records = NULL;
        *out_count = 0;
        return GLOG_OK;
    }
    if (count > SIZE_MAX / sizeof(*records)) {
        return GLOG_OUT_OF_MEMORY;
    }
    records = (glog_record*)calloc(count, sizeof(*records));
    if (records == NULL) {
        return GLOG_OUT_OF_MEMORY;
    }
    for (index = 0; index < count; ++index) {
        glog_status status = read_record(
            reader,
            reader->metadata[start + index].offset,
            &records[index],
            NULL
        );
        if (status != GLOG_OK) {
            glog_records_free(records, count);
            return status;
        }
    }
    *out_records = records;
    *out_count = count;
    return GLOG_OK;
}

glog_status glog_read_last(
    glog_reader* reader,
    size_t limit,
    glog_record** out_records,
    size_t* out_count
) {
    size_t count;
    if (reader == NULL || out_records == NULL || out_count == NULL) {
        return GLOG_INVALID_ARGUMENT;
    }
    count = limit < reader->count ? limit : reader->count;
    return read_slice(reader, reader->count - count, count, out_records, out_count);
}

glog_status glog_read_range(
    glog_reader* reader,
    int64_t start_id,
    size_t limit,
    glog_record** out_records,
    size_t* out_count
) {
    size_t low = 0;
    size_t high;
    size_t count;
    if (reader == NULL || start_id <= 0 || out_records == NULL || out_count == NULL) {
        return GLOG_INVALID_ARGUMENT;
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

void glog_record_free(glog_record* record) {
    if (record == NULL) {
        return;
    }
    free(record->payload);
    memset(record, 0, sizeof(*record));
}

void glog_records_free(glog_record* records, size_t count) {
    size_t index;
    if (records == NULL) {
        return;
    }
    for (index = 0; index < count; ++index) {
        glog_record_free(&records[index]);
    }
    free(records);
}

static int metadata_equal(const glog_meta* left, const glog_meta* right) {
    return left->id == right->id &&
        left->timestamp_millis == right->timestamp_millis &&
        left->type == right->type && left->flags == right->flags &&
        left->offset == right->offset && left->length == right->length;
}

static glog_status validate_index_stream(
    FILE* index,
    int64_t index_size,
    uint64_t* out_count,
    char* error,
    size_t error_size
) {
    uint64_t count;
    uint64_t ordinal;
    int64_t previous_id = 0;
    int64_t expected_offset = GLOG_HEADER_SIZE;
    uint8_t bytes[GLOG_INDEX_ENTRY_SIZE];

    if (index_size < GLOG_HEADER_SIZE ||
        (index_size - GLOG_HEADER_SIZE) % GLOG_INDEX_ENTRY_SIZE != 0) {
        (void)snprintf(error, error_size, "%s", "GIDX has trailing or incomplete bytes.");
        return GLOG_CORRUPT;
    }
    count = (uint64_t)(index_size - GLOG_HEADER_SIZE) / GLOG_INDEX_ENTRY_SIZE;
    if (glog_fseek(index, GLOG_HEADER_SIZE, SEEK_SET) != 0) {
        (void)snprintf(error, error_size, "%s", "Could not seek to the first GIDX entry.");
        return GLOG_IO_ERROR;
    }
    for (ordinal = 0; ordinal < count; ++ordinal) {
        int64_t id;
        int64_t offset;
        int32_t length;
        if (fread(bytes, 1, sizeof(bytes), index) != sizeof(bytes)) {
            (void)snprintf(error, error_size, "%s", "Could not read a complete GIDX entry.");
            return GLOG_IO_ERROR;
        }
        id = read_i64_be(bytes);
        offset = read_i64_be(bytes + 24);
        length = read_i32_be(bytes + 32);
        if (id <= previous_id) {
            (void)snprintf(error, error_size, "%s", "GIDX ids are not strictly increasing.");
            return GLOG_CORRUPT;
        }
        if (offset != expected_offset) {
            (void)snprintf(error, error_size, "%s", "GIDX offsets overlap or leave a gap.");
            return GLOG_CORRUPT;
        }
        if (length < GLOG_MIN_STORED_SIZE + 4 ||
            (uint32_t)length > GLOG_MAX_PAYLOAD + GLOG_MIN_STORED_SIZE + 4U ||
            offset > INT64_MAX - length) {
            (void)snprintf(error, error_size, "%s", "GIDX record length or end offset is invalid.");
            return GLOG_CORRUPT;
        }
        previous_id = id;
        expected_offset = offset + length;
    }
    *out_count = count;
    error[0] = '\0';
    return GLOG_OK;
}

glog_status glog_verify_store(
    const char* glog_path,
    const char* gidx_path,
    glog_verify_result* out_result
) {
    glog_reader* reader = NULL;
    FILE* index = NULL;
    glog_status status;
    int64_t index_size;
    uint64_t count;
    uint64_t ordinal;
    uint8_t bytes[GLOG_INDEX_ENTRY_SIZE];
    char index_error[256] = {0};

    if (out_result == NULL || glog_path == NULL || gidx_path == NULL) {
        return GLOG_INVALID_ARGUMENT;
    }
    reset_result(out_result);
    {
        FILE* log = fopen(glog_path, "rb");
        if (log == NULL) {
            out_result->issue_count = 1;
            set_message(out_result, "Could not open GLOG.");
            return GLOG_IO_ERROR;
        }
        status = open_file(log, &reader, &out_result->issue_kind);
    }
    if (status != GLOG_OK) {
        out_result->issue_count = 1;
        set_message(out_result, "GLOG validation failed.");
        return status;
    }
    index = fopen(gidx_path, "rb");
    if (index == NULL) {
        status = GLOG_IO_ERROR;
        set_message(out_result, "Could not open GIDX.");
        goto cleanup;
    }
    status = validate_header(index, "GIDX", NULL);
    if (status != GLOG_OK || file_size(index, &index_size) != GLOG_OK) {
        out_result->issue_kind = GLOG_ISSUE_INDEX_CORRUPT;
        set_message(out_result, "GIDX validation failed.");
        goto cleanup;
    }
    status = validate_index_stream(index, index_size, &count, index_error, sizeof(index_error));
    if (status != GLOG_OK) {
        out_result->issue_kind = GLOG_ISSUE_INDEX_CORRUPT;
        set_message(out_result, index_error);
        goto cleanup;
    }
    out_result->record_count = (uint64_t)reader->count;
    out_result->index_entry_count = count;
    if (count != (uint64_t)reader->count) {
        status = GLOG_CORRUPT;
        out_result->issue_kind = GLOG_ISSUE_INDEX_OUT_OF_SYNC;
        set_message(out_result, "Data and index counts differ.");
        goto cleanup;
    }
    if (glog_fseek(index, GLOG_HEADER_SIZE, SEEK_SET) != 0) {
        status = GLOG_IO_ERROR;
        out_result->issue_kind = GLOG_ISSUE_INDEX_CORRUPT;
        set_message(out_result, "Could not seek to the first GIDX entry.");
        goto cleanup;
    }
    for (ordinal = 0; ordinal < count; ++ordinal) {
        glog_meta meta;
        if (fread(bytes, 1, sizeof(bytes), index) != sizeof(bytes)) {
            status = GLOG_IO_ERROR;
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
            status = GLOG_CORRUPT;
            out_result->issue_kind = GLOG_ISSUE_INDEX_OUT_OF_SYNC;
            set_message(out_result, "GIDX entry does not match GLOG.");
            goto cleanup;
        }
    }
    out_result->ok = 1;
    set_message(out_result, "Data and index are valid format-v1 files.");
    status = GLOG_OK;

cleanup:
    if (status != GLOG_OK) {
        out_result->issue_count = 1;
    }
    if (index != NULL) {
        (void)fclose(index);
    }
    glog_close(reader);
    return status;
}

glog_status glog_read_magic(const char* path, char out_magic[5]) {
    FILE* file;
    if (path == NULL || path[0] == '\0' || out_magic == NULL) {
        return GLOG_INVALID_ARGUMENT;
    }
    out_magic[0] = '\0';
    file = fopen(path, "rb");
    if (file == NULL) {
        return GLOG_IO_ERROR;
    }
    if (fread(out_magic, 1, 4, file) != 4) {
        (void)fclose(file);
        return GLOG_IO_ERROR;
    }
    (void)fclose(file);
    out_magic[4] = '\0';
    return GLOG_OK;
}

glog_status glog_verify_file(const char* path, glog_verify_result* out_result) {
    char magic[5];
    glog_status status;
    if (out_result == NULL) {
        return GLOG_INVALID_ARGUMENT;
    }
    reset_result(out_result);
    status = glog_read_magic(path, magic);
    if (status != GLOG_OK) {
        out_result->issue_count = 1;
        set_message(out_result, "Could not read file magic.");
        return status;
    }
    if (strcmp(magic, "GLOG") == 0) {
        glog_reader* reader = NULL;
        FILE* file = fopen(path, "rb");
        if (file == NULL) {
            status = GLOG_IO_ERROR;
        } else {
            status = open_file(file, &reader, &out_result->issue_kind);
        }
        if (status == GLOG_OK) {
            out_result->record_count = (uint64_t)reader->count;
            out_result->ok = 1;
            set_message(out_result, "GLOG is valid.");
        }
        glog_close(reader);
    } else if (strcmp(magic, "GIDX") == 0) {
        FILE* file = fopen(path, "rb");
        int64_t size = 0;
        uint64_t count = 0;
        char error[256] = {0};
        if (file == NULL) {
            status = GLOG_IO_ERROR;
        } else {
            status = validate_header(file, "GIDX", NULL);
            if (status == GLOG_OK) {
                status = file_size(file, &size);
            }
            if (status == GLOG_OK) {
                status = validate_index_stream(file, size, &count, error, sizeof(error));
            }
            (void)fclose(file);
        }
        if (status == GLOG_OK) {
            out_result->index_entry_count = count;
            out_result->ok = 1;
            set_message(out_result, "GIDX structure is valid.");
        } else if (file != NULL && error[0] != '\0') {
            out_result->issue_kind = GLOG_ISSUE_INDEX_CORRUPT;
            set_message(out_result, error);
        }
    } else {
        status = GLOG_BAD_MAGIC;
    }
    if (status != GLOG_OK) {
        out_result->issue_count = 1;
        if (out_result->message[0] == '\0') {
            set_message(out_result, "File validation failed.");
        }
    }
    return status;
}

const char* glog_status_name(glog_status status) {
    switch (status) {
        case GLOG_OK: return "GLOG_OK";
        case GLOG_ERROR: return "GLOG_ERROR";
        case GLOG_INVALID_ARGUMENT: return "GLOG_INVALID_ARGUMENT";
        case GLOG_IO_ERROR: return "GLOG_IO_ERROR";
        case GLOG_BAD_MAGIC: return "GLOG_BAD_MAGIC";
        case GLOG_UNSUPPORTED: return "GLOG_UNSUPPORTED";
        case GLOG_CORRUPT: return "GLOG_CORRUPT";
        case GLOG_OUT_OF_MEMORY: return "GLOG_OUT_OF_MEMORY";
        default: return "GLOG_UNKNOWN_STATUS";
    }
}

const char* glog_issue_kind_name(glog_issue_kind kind) {
    switch (kind) {
        case GLOG_ISSUE_NONE: return "NONE";
        case GLOG_ISSUE_INVALID_MAGIC: return "INVALID_MAGIC";
        case GLOG_ISSUE_UNSUPPORTED_VERSION: return "UNSUPPORTED_VERSION";
        case GLOG_ISSUE_INVALID_ID: return "INVALID_ID";
        case GLOG_ISSUE_DUPLICATE_ID: return "DUPLICATE_ID";
        case GLOG_ISSUE_NON_MONOTONIC_ID: return "NON_MONOTONIC_ID";
        case GLOG_ISSUE_PARTIAL_LAST_RECORD: return "PARTIAL_LAST_RECORD";
        case GLOG_ISSUE_INVALID_LENGTH: return "INVALID_LENGTH";
        case GLOG_ISSUE_CRC_MISMATCH: return "CRC_MISMATCH";
        case GLOG_ISSUE_INDEX_CORRUPT: return "INDEX_CORRUPT";
        case GLOG_ISSUE_INDEX_OUT_OF_SYNC: return "INDEX_OUT_OF_SYNC";
        default: return "UNKNOWN";
    }
}
