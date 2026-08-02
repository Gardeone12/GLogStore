#include "gardelogstore/garde_log.h"

/*
 * These checks intentionally exercise the API inside assert expressions.
 * Release builds define NDEBUG, so re-enable assertions for this test binary.
 */
#ifdef NDEBUG
#undef NDEBUG
#endif
#include <assert.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#if defined(_WIN32)
#include <windows.h>
#else
#include <dirent.h>
#endif

#ifndef GARDE_LOG_TEST_VECTORS
#error GARDE_LOG_TEST_VECTORS must identify the shared test-vectors directory
#endif

typedef struct expected_record {
    int64_t id;
    int64_t timestamp_millis;
    int32_t type;
    int32_t flags;
    uint8_t* payload;
    size_t payload_len;
} expected_record;

typedef struct expected_vector {
    int valid;
    char expected_error[64];
    expected_record* records;
    size_t count;
} expected_vector;

typedef struct manifest_entry {
    char name[128];
    int valid;
    char expected_error[64];
} manifest_entry;

typedef struct vector_manifest {
    manifest_entry* entries;
    size_t count;
} vector_manifest;

static void root_path(char* output, size_t size, const char* file) {
    int written = snprintf(output, size, "%s/%s", GARDE_LOG_TEST_VECTORS, file);
    assert(written > 0 && (size_t)written < size);
}

static void vector_path(char* output, size_t size, const char* vector, const char* file) {
    int written = snprintf(output, size, "%s/%s/%s", GARDE_LOG_TEST_VECTORS, vector, file);
    assert(written > 0 && (size_t)written < size);
}

static int file_exists(const char* path) {
    FILE* file = fopen(path, "rb");
    if (file == NULL) return 0;
    assert(fclose(file) == 0);
    return 1;
}

static int valid_fixture_name(const char* name) {
    const unsigned char* cursor = (const unsigned char*)name;
    if (!((*cursor >= 'a' && *cursor <= 'z') || (*cursor >= '0' && *cursor <= '9'))) return 0;
    for (++cursor; *cursor != '\0'; ++cursor) {
        if (!((*cursor >= 'a' && *cursor <= 'z') || (*cursor >= '0' && *cursor <= '9') || *cursor == '-')) {
            return 0;
        }
    }
    return 1;
}

static int valid_issue_name(const char* name) {
    const unsigned char* cursor = (const unsigned char*)name;
    if (!(*cursor >= 'A' && *cursor <= 'Z')) return 0;
    for (++cursor; *cursor != '\0'; ++cursor) {
        if (!((*cursor >= 'A' && *cursor <= 'Z') || (*cursor >= '0' && *cursor <= '9') || *cursor == '_')) {
            return 0;
        }
    }
    return 1;
}

static const manifest_entry* find_manifest_entry(const vector_manifest* manifest, const char* name) {
    size_t index;
    for (index = 0; index < manifest->count; ++index) {
        if (strcmp(manifest->entries[index].name, name) == 0) return &manifest->entries[index];
    }
    return NULL;
}

static vector_manifest read_manifest(void) {
    char path[1024];
    char line[512];
    FILE* file;
    vector_manifest manifest;
    size_t capacity = 0;
    size_t line_number = 0;
    memset(&manifest, 0, sizeof(manifest));
    root_path(path, sizeof(path), "manifest.tsv");
    file = fopen(path, "rb");
    assert(file != NULL);
    while (fgets(line, sizeof(line), file) != NULL) {
        char* first_tab;
        char* second_tab;
        const char* validity;
        const char* expected_error;
        manifest_entry* entry;
        size_t length;
        size_t name_length;
        size_t error_length;
        ++line_number;
        length = strlen(line);
        assert(length > 0);
        assert(line[length - 1] == '\n' || feof(file));
        while (length > 0 && (line[length - 1] == '\n' || line[length - 1] == '\r')) line[--length] = '\0';
        if (length == 0 || line[0] == '#') continue;
        first_tab = strchr(line, '\t');
        assert(first_tab != NULL);
        second_tab = strchr(first_tab + 1, '\t');
        assert(second_tab != NULL && strchr(second_tab + 1, '\t') == NULL);
        *first_tab = '\0';
        *second_tab = '\0';
        validity = first_tab + 1;
        expected_error = second_tab + 1;
        assert(valid_fixture_name(line));
        assert(find_manifest_entry(&manifest, line) == NULL);
        assert(strcmp(validity, "true") == 0 || strcmp(validity, "false") == 0);
        if (strcmp(validity, "true") == 0) {
            assert(strcmp(expected_error, "-") == 0);
        } else {
            assert(valid_issue_name(expected_error));
        }
        if (manifest.count == capacity) {
            size_t next = capacity == 0 ? 16U : capacity * 2U;
            manifest_entry* grown = (manifest_entry*)realloc(manifest.entries, next * sizeof(*grown));
            assert(grown != NULL);
            manifest.entries = grown;
            capacity = next;
        }
        entry = &manifest.entries[manifest.count++];
        memset(entry, 0, sizeof(*entry));
        name_length = strlen(line);
        error_length = strcmp(expected_error, "-") == 0 ? 0U : strlen(expected_error);
        assert(name_length < sizeof(entry->name) && error_length < sizeof(entry->expected_error));
        memcpy(entry->name, line, name_length + 1U);
        entry->valid = strcmp(validity, "true") == 0;
        if (error_length > 0) memcpy(entry->expected_error, expected_error, error_length + 1U);
    }
    assert(ferror(file) == 0);
    assert(fclose(file) == 0);
    assert(line_number > 0 && manifest.count > 0);
    return manifest;
}

static void assert_registered_fixture_directory(const vector_manifest* manifest, const char* name) {
    char expected_path[1024];
    if (strcmp(name, ".") == 0 || strcmp(name, "..") == 0) return;
    vector_path(expected_path, sizeof(expected_path), name, "expected.json");
    if (file_exists(expected_path) && find_manifest_entry(manifest, name) == NULL) {
        fprintf(stderr, "Fixture directory is missing from manifest.tsv: %s\n", name);
        assert(0 && "unregistered fixture directory");
    }
}

static void verify_manifest_coverage(const vector_manifest* manifest) {
    size_t index;
    for (index = 0; index < manifest->count; ++index) {
        char path[1024];
        vector_path(path, sizeof(path), manifest->entries[index].name, "store.glog");
        assert(file_exists(path));
        vector_path(path, sizeof(path), manifest->entries[index].name, "store.gidx");
        assert(file_exists(path));
        vector_path(path, sizeof(path), manifest->entries[index].name, "expected.json");
        assert(file_exists(path));
    }
#if defined(_WIN32)
    {
        char pattern[1024];
        WIN32_FIND_DATAA data;
        HANDLE search;
        root_path(pattern, sizeof(pattern), "*");
        search = FindFirstFileA(pattern, &data);
        assert(search != INVALID_HANDLE_VALUE);
        do {
            if ((data.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) != 0) {
                assert_registered_fixture_directory(manifest, data.cFileName);
            }
        } while (FindNextFileA(search, &data));
        assert(GetLastError() == ERROR_NO_MORE_FILES);
        assert(FindClose(search) != 0);
    }
#else
    {
        DIR* directory = opendir(GARDE_LOG_TEST_VECTORS);
        struct dirent* item;
        assert(directory != NULL);
        while ((item = readdir(directory)) != NULL) assert_registered_fixture_directory(manifest, item->d_name);
        assert(closedir(directory) == 0);
    }
#endif
}

static char* read_text(const char* path) {
    FILE* file = fopen(path, "rb");
    long size;
    char* text;
    assert(file != NULL);
    assert(fseek(file, 0, SEEK_END) == 0);
    size = ftell(file);
    assert(size >= 0 && fseek(file, 0, SEEK_SET) == 0);
    text = (char*)malloc((size_t)size + 1U);
    assert(text != NULL);
    assert(fread(text, 1, (size_t)size, file) == (size_t)size);
    text[size] = '\0';
    assert(fclose(file) == 0);
    return text;
}

static unsigned int base64_value(char value) {
    if (value >= 'A' && value <= 'Z') return (unsigned int)(value - 'A');
    if (value >= 'a' && value <= 'z') return (unsigned int)(value - 'a' + 26);
    if (value >= '0' && value <= '9') return (unsigned int)(value - '0' + 52);
    if (value == '+') return 62U;
    if (value == '/') return 63U;
    assert(0 && "invalid base64 character");
    return 0;
}

static uint8_t* decode_base64(const char* text, size_t length, size_t* out_length) {
    size_t padding = length == 0 ? 0 : (text[length - 1] == '=' ? 1U : 0U);
    size_t index;
    size_t output_index = 0;
    uint8_t* output;
    if (length > 1 && text[length - 2] == '=') padding += 1U;
    assert(length % 4U == 0U);
    *out_length = length / 4U * 3U - padding;
    output = *out_length == 0 ? NULL : (uint8_t*)malloc(*out_length);
    assert(*out_length == 0 || output != NULL);
    for (index = 0; index < length; index += 4U) {
        unsigned int a = base64_value(text[index]);
        unsigned int b = base64_value(text[index + 1]);
        unsigned int c = text[index + 2] == '=' ? 0U : base64_value(text[index + 2]);
        unsigned int d = text[index + 3] == '=' ? 0U : base64_value(text[index + 3]);
        unsigned int bits = (a << 18U) | (b << 12U) | (c << 6U) | d;
        if (output_index < *out_length) output[output_index++] = (uint8_t)(bits >> 16U);
        if (output_index < *out_length) output[output_index++] = (uint8_t)(bits >> 8U);
        if (output_index < *out_length) output[output_index++] = (uint8_t)bits;
    }
    return output;
}

static const char* parse_number(const char* cursor, int64_t* output) {
    char* end;
    *output = (int64_t)strtoll(cursor, &end, 10);
    assert(end != cursor);
    return end;
}

static expected_vector parse_expected(const char* path) {
    expected_vector expected;
    char* text = read_text(path);
    const char* error;
    const char* cursor;
    size_t capacity = 0;
    memset(&expected, 0, sizeof(expected));
    expected.valid = strstr(text, "\"valid\":true") != NULL;
    error = strstr(text, "\"expectedError\":");
    assert(error != NULL);
    error += strlen("\"expectedError\":");
    if (*error == '"') {
        const char* end = strchr(error + 1, '"');
        size_t length;
        assert(end != NULL);
        length = (size_t)(end - error - 1);
        assert(length < sizeof(expected.expected_error));
        memcpy(expected.expected_error, error + 1, length);
        expected.expected_error[length] = '\0';
    }

    cursor = text;
    while ((cursor = strstr(cursor, "{\"id\":")) != NULL) {
        expected_record* record;
        int64_t numeric;
        const char* payload;
        const char* payload_end;
        if (expected.count == capacity) {
            size_t next = capacity == 0 ? 4U : capacity * 2U;
            expected_record* grown = (expected_record*)realloc(expected.records, next * sizeof(*grown));
            assert(grown != NULL);
            expected.records = grown;
            capacity = next;
        }
        record = &expected.records[expected.count];
        memset(record, 0, sizeof(*record));
        cursor = parse_number(cursor + strlen("{\"id\":"), &record->id);
        assert(strncmp(cursor, ",\"timestampMillis\":", 19) == 0);
        cursor = parse_number(cursor + 19, &record->timestamp_millis);
        assert(strncmp(cursor, ",\"type\":", 8) == 0);
        cursor = parse_number(cursor + 8, &numeric);
        record->type = (int32_t)numeric;
        assert(strncmp(cursor, ",\"flags\":", 9) == 0);
        cursor = parse_number(cursor + 9, &numeric);
        record->flags = (int32_t)numeric;
        assert(strncmp(cursor, ",\"payloadBase64\":\"", 18) == 0);
        payload = cursor + 18;
        payload_end = strchr(payload, '"');
        assert(payload_end != NULL);
        record->payload = decode_base64(payload, (size_t)(payload_end - payload), &record->payload_len);
        ++expected.count;
        cursor = payload_end;
    }
    free(text);
    return expected;
}

static void free_expected(expected_vector* expected) {
    size_t index;
    for (index = 0; index < expected->count; ++index) free(expected->records[index].payload);
    free(expected->records);
    memset(expected, 0, sizeof(*expected));
}

static void verify_all_vectors(void) {
    vector_manifest manifest = read_manifest();
    size_t vector_index;
    verify_manifest_coverage(&manifest);
    for (vector_index = 0; vector_index < manifest.count; ++vector_index) {
        const manifest_entry* entry = &manifest.entries[vector_index];
        char glog[1024];
        char gidx[1024];
        char expected_path[1024];
        garde_log_verify_result result;
        garde_log_status status;
        expected_vector expected;
        vector_path(glog, sizeof(glog), entry->name, "store.glog");
        vector_path(gidx, sizeof(gidx), entry->name, "store.gidx");
        vector_path(expected_path, sizeof(expected_path), entry->name, "expected.json");
        expected = parse_expected(expected_path);
        assert(expected.valid == entry->valid);
        assert(strcmp(expected.expected_error, entry->expected_error) == 0);
        status = garde_log_verify_store(glog, gidx, &result);
        if (entry->valid) {
            garde_log_reader* reader = NULL;
            garde_log_record* records = NULL;
            size_t count = 0;
            size_t record_index;
            assert(status == GARDE_LOG_OK && result.ok == 1);
            assert(result.issue_kind == GARDE_LOG_ISSUE_NONE);
            assert(result.record_count == expected.count && result.index_entry_count == expected.count);
            assert(garde_log_open(glog, &reader) == GARDE_LOG_OK);
            assert(garde_log_record_count(reader) == expected.count);
            assert(garde_log_read_range(reader, expected.count == 0 ? 1 : expected.records[0].id,
                expected.count, &records, &count) == GARDE_LOG_OK);
            assert(count == expected.count);
            for (record_index = 0; record_index < count; ++record_index) {
                expected_record* wanted = &expected.records[record_index];
                garde_log_record* actual = &records[record_index];
                assert(actual->id == wanted->id);
                assert(actual->timestamp_millis == wanted->timestamp_millis);
                assert(actual->type == wanted->type && actual->flags == wanted->flags);
                assert(actual->payload_len == wanted->payload_len);
                assert(actual->payload_len == 0 || memcmp(actual->payload, wanted->payload, actual->payload_len) == 0);
            }
            garde_log_records_free(records, count);
            garde_log_close(reader);
        } else {
            assert(status != GARDE_LOG_OK && result.ok == 0 && result.issue_count == 1);
            if (strcmp(garde_log_issue_kind_name(result.issue_kind), entry->expected_error) != 0) {
                fprintf(stderr, "%s: expected %s, got %s (%s)\n", entry->name,
                    entry->expected_error, garde_log_issue_kind_name(result.issue_kind), result.message);
                assert(0 && "unexpected issue kind");
            }
        }
        free_expected(&expected);
    }
    free(manifest.entries);
}

int main(void) {
    char glog[1024];
    char gidx[1024];
    garde_log_verify_result result;
    garde_log_reader* reader = NULL;
    garde_log_record record;
    garde_log_record* records = NULL;
    garde_log_status status;
    size_t count = 0;
    int found = 0;

    verify_all_vectors();

    vector_path(glog, sizeof(glog), "basic", "store.glog");
    vector_path(gidx, sizeof(gidx), "basic", "store.gidx");
    assert(garde_log_verify_file(glog, &result) == GARDE_LOG_OK);
    assert(result.record_count == 2 && result.index_entry_count == 0);
    assert(garde_log_verify_file(gidx, &result) == GARDE_LOG_OK);
    assert(result.record_count == 0 && result.index_entry_count == 2);

    status = garde_log_open(glog, &reader);
    assert(status == GARDE_LOG_OK);
    status = garde_log_read_by_id(reader, 1, &record, &found);
    assert(status == GARDE_LOG_OK && found == 1);
    assert(record.payload_len == 5 && memcmp(record.payload, "hello", 5) == 0);
    garde_log_record_free(&record);
    status = garde_log_read_by_id(reader, 100, &record, &found);
    assert(status == GARDE_LOG_OK && found == 0);
    assert(garde_log_reader_error(reader)[0] == '\0');
    status = garde_log_read_last(reader, 1, &records, &count);
    assert(status == GARDE_LOG_OK && count == 1 && records[0].id == 2);
    garde_log_records_free(records, count);
    garde_log_close(reader);

#if defined(_WIN32)
    reader = NULL;
    status = garde_log_open_w(L"../../test-vectors/basic/store.glog", &reader);
    assert(status == GARDE_LOG_OK);
    assert(garde_log_record_count(reader) == 2);
    garde_log_close(reader);
#endif

    puts("C API shared-vector tests passed.");
    return 0;
}
