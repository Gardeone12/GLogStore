#include "glog/Glog.hpp"

#include "glog/GlogError.hpp"

#include <algorithm>
#include <filesystem>
#include <limits>
#include <utility>

namespace glog {
namespace {

void check(glog_status status, const char* operation) {
    if (status != GLOG_OK) {
        throw GlogError(
            std::string(operation) + " failed: " + glog_status_name(status)
        );
    }
}

void validateName(const std::string& name) {
    if (name.empty() || name == "." || name == ".." ||
        name.find_first_of("/\\:") != std::string::npos ||
        std::any_of(name.begin(), name.end(), [](unsigned char value) { return value < 0x20; })) {
        throw GlogError("store name must be one safe file-name component");
    }
}

GlogRecord convert(const glog_record& record) {
    GlogRecord result;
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

Glog::Glog(std::string directory, std::string name)
    : directory_(std::filesystem::path(std::move(directory)).lexically_normal().string()),
      name_(std::move(name)) {
    validateName(name_);
    check(glog_open(glogPath().c_str(), &reader_), "open");
}

Glog::~Glog() {
    glog_close(reader_);
}

Glog::Glog(Glog&& other) noexcept
    : directory_(std::move(other.directory_)),
      name_(std::move(other.name_)),
      reader_(std::exchange(other.reader_, nullptr)) {}

Glog& Glog::operator=(Glog&& other) noexcept {
    if (this != &other) {
        glog_close(reader_);
        directory_ = std::move(other.directory_);
        name_ = std::move(other.name_);
        reader_ = std::exchange(other.reader_, nullptr);
    }
    return *this;
}

std::string Glog::glogPath() const {
    return (std::filesystem::path(directory_) / (name_ + ".glog")).string();
}

std::string Glog::gidxPath() const {
    return (std::filesystem::path(directory_) / (name_ + ".gidx")).string();
}

bool Glog::verify() const {
    glog_verify_result result{};
    return glog_verify_store(glogPath().c_str(), gidxPath().c_str(), &result) == GLOG_OK &&
        result.ok != 0;
}

std::uint64_t Glog::size() const noexcept {
    return glog_record_count(reader_);
}

std::optional<GlogRecord> Glog::readById(std::int64_t id) const {
    glog_record record{};
    int found = 0;
    check(glog_read_by_id(reader_, id, &record, &found), "read by id");
    if (found == 0) {
        return std::nullopt;
    }
    try {
        auto result = convert(record);
        glog_record_free(&record);
        return result;
    } catch (...) {
        glog_record_free(&record);
        throw;
    }
}

std::vector<GlogRecord> Glog::readLast(std::size_t limit) const {
    glog_record* records = nullptr;
    std::size_t count = 0;
    check(glog_read_last(reader_, limit, &records, &count), "read last");
    return convertAndRelease(records, count);
}

std::vector<GlogRecord> Glog::readRange(
    std::int64_t startId,
    std::size_t limit
) const {
    glog_record* records = nullptr;
    std::size_t count = 0;
    check(glog_read_range(reader_, startId, limit, &records, &count), "read range");
    return convertAndRelease(records, count);
}

std::vector<GlogRecord> Glog::convertAndRelease(
    glog_record* records,
    std::size_t count
) {
    try {
        std::vector<GlogRecord> result;
        result.reserve(count);
        for (std::size_t index = 0; index < count; ++index) {
            result.push_back(convert(records[index]));
        }
        glog_records_free(records, count);
        return result;
    } catch (...) {
        glog_records_free(records, count);
        throw;
    }
}

}  // namespace glog
