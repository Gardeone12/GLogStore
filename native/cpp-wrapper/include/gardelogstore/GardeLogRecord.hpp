#pragma once

#include <cstdint>
#include <vector>

namespace gardelogstore {

struct GardeLogRecord {
    long long id = 0;
    long long timestampMillis = 0;
    int type = 0;
    int flags = 0;
    std::vector<std::uint8_t> payload;
};

}  // namespace gardelogstore
