#include "gardelogstore/GardeLogStore.hpp"

#include <iostream>
#include <string>

namespace {

void printUsage() {
    std::cerr
        << "Usage:\n"
        << "  gardelogstore-cli verify <directory> <name>\n"
        << "  gardelogstore-cli paths <directory> <name>\n";
}

}  // namespace

int main(int argc, char** argv) {
    if (argc < 4) {
        printUsage();
        return 1;
    }

    const std::string command = argv[1];
    gardelogstore::GardeLogStore store(argv[2], argv[3]);

    if (command == "verify") {
        const bool ok = store.verify();
        std::cout << (ok ? "OK" : "FAILED") << '\n';
        return ok ? 0 : 2;
    }

    if (command == "paths") {
        std::cout << store.glogPath() << '\n';
        std::cout << store.gidxPath() << '\n';
        return 0;
    }

    printUsage();
    return 1;
}
