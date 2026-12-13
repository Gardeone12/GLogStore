#pragma once

#include <stdexcept>
#include <string>

namespace glog {

class GlogError : public std::runtime_error {
public:
    explicit GlogError(const std::string& message)
        : std::runtime_error(message) {}
};

}  // namespace glog
