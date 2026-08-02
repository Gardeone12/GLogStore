#pragma once

#include <stdexcept>
#include <string>

namespace gardelogstore {

class GardeLogError : public std::runtime_error {
public:
    explicit GardeLogError(const std::string& message)
        : std::runtime_error(message) {}
};

}  // namespace gardelogstore
