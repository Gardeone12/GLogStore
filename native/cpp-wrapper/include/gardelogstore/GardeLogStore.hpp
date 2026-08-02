#pragma once

#include "gardelogstore/GardeLogRecord.hpp"
#include "gardelogstore/garde_log.h"

#include <cstddef>
#include <cstdint>
#include <optional>
#include <string>
#include <vector>

namespace gardelogstore {

class GardeLogStore {
public:
    GardeLogStore(std::string directory, std::string name);
    ~GardeLogStore();

    GardeLogStore(const GardeLogStore&) = delete;
    GardeLogStore& operator=(const GardeLogStore&) = delete;
    GardeLogStore(GardeLogStore&& other) noexcept;
    GardeLogStore& operator=(GardeLogStore&& other) noexcept;

    [[nodiscard]] bool verify() const;
    [[nodiscard]] std::string glogPath() const;
    [[nodiscard]] std::string gidxPath() const;
    [[nodiscard]] std::uint64_t size() const noexcept;
    [[nodiscard]] std::optional<GardeLogRecord> readById(std::int64_t id) const;
    [[nodiscard]] std::vector<GardeLogRecord> readLast(std::size_t limit) const;
    [[nodiscard]] std::vector<GardeLogRecord> readRange(
        std::int64_t startId,
        std::size_t limit
    ) const;

private:
    static std::vector<GardeLogRecord> convertAndRelease(
        garde_log_record* records,
        std::size_t count
    );

    std::string directory_;
    std::string name_;
    garde_log_reader* reader_ = nullptr;
};

}  // namespace gardelogstore
