#pragma once

#include "glog/GlogRecord.hpp"
#include "glog/glog.h"

#include <cstddef>
#include <cstdint>
#include <optional>
#include <string>
#include <vector>

namespace glog {

class Glog {
public:
    Glog(std::string directory, std::string name);
    ~Glog();

    Glog(const Glog&) = delete;
    Glog& operator=(const Glog&) = delete;
    Glog(Glog&& other) noexcept;
    Glog& operator=(Glog&& other) noexcept;

    [[nodiscard]] bool verify() const;
    [[nodiscard]] std::string glogPath() const;
    [[nodiscard]] std::string gidxPath() const;
    [[nodiscard]] std::uint64_t size() const noexcept;
    [[nodiscard]] std::optional<GlogRecord> readById(std::int64_t id) const;
    [[nodiscard]] std::vector<GlogRecord> readLast(std::size_t limit) const;
    [[nodiscard]] std::vector<GlogRecord> readRange(
        std::int64_t startId,
        std::size_t limit
    ) const;

private:
    static std::vector<GlogRecord> convertAndRelease(
        glog_record* records,
        std::size_t count
    );

    std::string directory_;
    std::string name_;
    glog_reader* reader_ = nullptr;
};

}  // namespace glog
