#include "gardelogstore/GardeLogStore.hpp"

#include "gardelogstore/GardeLogError.hpp"

#include <algorithm>
#include <filesystem>
#include <limits>
#include <utility>

namespace gardelogstore {
namespace {

void check(garde_log_status status, const char* operation) {
    if (status != GARDE_LOG_OK) {
        throw GardeLogError(
            std::string(operation) + " failed: " + garde_log_status_name(status)
        );
    }
}

void validateName(const std::string& name) {
    if (name.empty() || name == "." || name == ".." ||
        name.find_first_of("/\\:") != std::string::npos ||
        std::any_of(name.begin(), name.end(), [](unsigned char value) { return value < 0x20; })) {
        throw GardeLogError("store name must be one safe file-name component");
    }
}

GardeLogRecord convert(const garde_log_record& record) {
    GardeLogRecord result;
    result.id = record.id;
    result.timestampMillis = record.timestamp_millis;
    result.type = record.type;
    result.flags = record.flags;
    if (record.payload_len != 0) {
        result.payload.assign(record.payload, record.payload + record.payload_len);
    }
    return result;
}

}  // namespace

GardeLogStore::GardeLogStore(std::string directory, std::string name)
    : directory_(std::filesystem::path(std::move(directory)).lexically_normal().string()),
      name_(std::move(name)) {
    validateName(name_);
    check(garde_log_open(glogPath().c_str(), &reader_), "open");
}

GardeLogStore::~GardeLogStore() {
    garde_log_close(reader_);
}

GardeLogStore::GardeLogStore(GardeLogStore&& other) noexcept
    : directory_(std::move(other.directory_)),
      name_(std::move(other.name_)),
      reader_(std::exchange(other.reader_, nullptr)) {}

GardeLogStore& GardeLogStore::operator=(GardeLogStore&& other) noexcept {
    if (this != &other) {
        garde_log_close(reader_);
        directory_ = std::move(other.directory_);
        name_ = std::move(other.name_);
        reader_ = std::exchange(other.reader_, nullptr);
    }
    return *this;
}

std::string GardeLogStore::glogPath() const {
    return (std::filesystem::path(directory_) / (name_ + ".glog")).string();
}

std::string GardeLogStore::gidxPath() const {
    return (std::filesystem::path(directory_) / (name_ + ".gidx")).string();
}

bool GardeLogStore::verify() const {
    garde_log_verify_result result{};
    return garde_log_verify_store(glogPath().c_str(), gidxPath().c_str(), &result) == GARDE_LOG_OK &&
        result.ok != 0;
}

std::uint64_t GardeLogStore::size() const noexcept {
    return garde_log_record_count(reader_);
}

std::optional<GardeLogRecord> GardeLogStore::readById(std::int64_t id) const {
    garde_log_record record{};
    int found = 0;
    check(garde_log_read_by_id(reader_, id, &record, &found), "read by id");
    if (found == 0) {
        return std::nullopt;
    }
    try {
        auto result = convert(record);
        garde_log_record_free(&record);
        return result;
    } catch (...) {
        garde_log_record_free(&record);
        throw;
    }
}

std::vector<GardeLogRecord> GardeLogStore::readLast(std::size_t limit) const {
    garde_log_record* records = nullptr;
    std::size_t count = 0;
    check(garde_log_read_last(reader_, limit, &records, &count), "read last");
    return convertAndRelease(records, count);
}

std::vector<GardeLogRecord> GardeLogStore::readRange(
    std::int64_t startId,
    std::size_t limit
) const {
    garde_log_record* records = nullptr;
    std::size_t count = 0;
    check(garde_log_read_range(reader_, startId, limit, &records, &count), "read range");
    return convertAndRelease(records, count);
}

std::vector<GardeLogRecord> GardeLogStore::convertAndRelease(
    garde_log_record* records,
    std::size_t count
) {
    try {
        std::vector<GardeLogRecord> result;
        result.reserve(count);
        for (std::size_t index = 0; index < count; ++index) {
            result.push_back(convert(records[index]));
        }
        garde_log_records_free(records, count);
        return result;
    } catch (...) {
        garde_log_records_free(records, count);
        throw;
    }
}

}  // namespace gardelogstore
