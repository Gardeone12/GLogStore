#include "gardelogstore/GardeLogError.hpp"
#include "gardelogstore/GardeLogStore.hpp"

/*
 * Several checks intentionally call the API inside assert expressions.
 * Release builds define NDEBUG, so keep assertions active for this test binary.
 */
#ifdef NDEBUG
#undef NDEBUG
#endif
#include <cassert>
#include <cstdint>
#include <filesystem>
#include <fstream>
#include <iterator>
#include <regex>
#include <string>
#include <vector>

#ifndef GARDE_LOG_TEST_VECTORS
#error GARDE_LOG_TEST_VECTORS must identify the shared test-vectors directory
#endif

namespace {

struct ExpectedVector {
    bool valid = false;
    std::string expectedError;
    std::vector<gardelogstore::GardeLogRecord> records;
};

struct ManifestEntry {
    std::string name;
    bool valid = false;
    std::string expectedError;
};

bool validFixtureName(const std::string& name) {
    if (name.empty() || !((name.front() >= 'a' && name.front() <= 'z') ||
            (name.front() >= '0' && name.front() <= '9'))) {
        return false;
    }
    for (const char value : name) {
        if (!((value >= 'a' && value <= 'z') || (value >= '0' && value <= '9') || value == '-')) {
            return false;
        }
    }
    return true;
}

bool validIssueName(const std::string& name) {
    if (name.empty() || name.front() < 'A' || name.front() > 'Z') {
        return false;
    }
    for (const char value : name) {
        if (!((value >= 'A' && value <= 'Z') || (value >= '0' && value <= '9') || value == '_')) {
            return false;
        }
    }
    return true;
}

std::vector<ManifestEntry> readManifest(const std::filesystem::path& root) {
    std::ifstream stream(root / "manifest.tsv", std::ios::binary);
    assert(stream);
    std::vector<ManifestEntry> entries;
    std::string line;
    while (std::getline(stream, line)) {
        if (!line.empty() && line.back() == '\r') {
            line.pop_back();
        }
        if (line.empty() || line.front() == '#') {
            continue;
        }
        const auto firstTab = line.find('\t');
        const auto secondTab = firstTab == std::string::npos ? std::string::npos : line.find('\t', firstTab + 1);
        assert(firstTab != std::string::npos && secondTab != std::string::npos);
        assert(line.find('\t', secondTab + 1) == std::string::npos);
        ManifestEntry entry;
        entry.name = line.substr(0, firstTab);
        const auto validity = line.substr(firstTab + 1, secondTab - firstTab - 1);
        const auto expectedError = line.substr(secondTab + 1);
        assert(validFixtureName(entry.name));
        assert(validity == "true" || validity == "false");
        entry.valid = validity == "true";
        if (entry.valid) {
            assert(expectedError == "-");
        } else {
            assert(validIssueName(expectedError));
            entry.expectedError = expectedError;
        }
        for (const auto& existing : entries) {
            assert(existing.name != entry.name);
        }
        entries.push_back(std::move(entry));
    }
    assert(stream.eof() && !entries.empty());
    return entries;
}

const ManifestEntry* findManifestEntry(const std::vector<ManifestEntry>& entries, const std::string& name) {
    for (const auto& entry : entries) {
        if (entry.name == name) {
            return &entry;
        }
    }
    return nullptr;
}

void verifyManifestCoverage(const std::filesystem::path& root, const std::vector<ManifestEntry>& entries) {
    for (const auto& entry : entries) {
        const auto directory = root / entry.name;
        assert(std::filesystem::is_regular_file(directory / "store.glog"));
        assert(std::filesystem::is_regular_file(directory / "store.gidx"));
        assert(std::filesystem::is_regular_file(directory / "expected.json"));
    }
    for (const auto& item : std::filesystem::directory_iterator(root)) {
        if (item.is_directory() && std::filesystem::is_regular_file(item.path() / "expected.json")) {
            assert(findManifestEntry(entries, item.path().filename().string()) != nullptr);
        }
    }
}

std::vector<std::uint8_t> decodeBase64(const std::string& text) {
    static const std::string alphabet =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    std::vector<std::uint8_t> output;
    unsigned int accumulator = 0;
    int bits = 0;
    for (const char value : text) {
        if (value == '=') {
            break;
        }
        const auto position = alphabet.find(value);
        assert(position != std::string::npos);
        accumulator = (accumulator << 6U) | static_cast<unsigned int>(position);
        bits += 6;
        if (bits >= 8) {
            bits -= 8;
            output.push_back(static_cast<std::uint8_t>(accumulator >> static_cast<unsigned int>(bits)));
            accumulator &= (1U << static_cast<unsigned int>(bits)) - 1U;
        }
    }
    return output;
}

ExpectedVector readExpected(const std::filesystem::path& path) {
    std::ifstream stream(path, std::ios::binary);
    assert(stream);
    const std::string json((std::istreambuf_iterator<char>(stream)), std::istreambuf_iterator<char>());
    ExpectedVector expected;
    expected.valid = json.find("\"valid\":true") != std::string::npos;

    const std::regex errorPattern(R"json("expectedError":(null|"([A-Z_]+)"))json");
    std::smatch errorMatch;
    assert(std::regex_search(json, errorMatch, errorPattern));
    if (errorMatch[1].str() != "null") {
        expected.expectedError = errorMatch[2].str();
    }

    const std::regex recordPattern(
        R"json(\{"id":(-?[0-9]+),"timestampMillis":(-?[0-9]+),"type":(-?[0-9]+),"flags":(-?[0-9]+),"payloadBase64":"([A-Za-z0-9+/=]*)"\})json"
    );
    for (std::sregex_iterator match(json.begin(), json.end(), recordPattern), end; match != end; ++match) {
        gardelogstore::GardeLogRecord record;
        record.id = std::stoll((*match)[1].str());
        record.timestampMillis = std::stoll((*match)[2].str());
        record.type = static_cast<std::int32_t>(std::stoll((*match)[3].str()));
        record.flags = static_cast<std::int32_t>(std::stoll((*match)[4].str()));
        record.payload = decodeBase64((*match)[5].str());
        expected.records.push_back(std::move(record));
    }
    return expected;
}

void verifySharedVectors() {
    const auto root = std::filesystem::path(GARDE_LOG_TEST_VECTORS);
    const auto manifest = readManifest(root);
    verifyManifestCoverage(root, manifest);
    for (const auto& entry : manifest) {
        const auto directory = root / entry.name;
        const auto expected = readExpected(directory / "expected.json");
        assert(expected.valid == entry.valid);
        assert(expected.expectedError == entry.expectedError);
        const auto glog = (directory / "store.glog").string();
        const auto gidx = (directory / "store.gidx").string();
        garde_log_verify_result verification{};
        const auto status = garde_log_verify_store(glog.c_str(), gidx.c_str(), &verification);
        if (entry.valid) {
            assert(status == GARDE_LOG_OK && verification.ok != 0);
            gardelogstore::GardeLogStore store(directory.string(), "store");
            assert(store.verify());
            assert(store.size() == expected.records.size());
            const auto actual = store.readRange(expected.records.empty() ? 1 : expected.records.front().id,
                expected.records.size());
            assert(actual.size() == expected.records.size());
            for (std::size_t ordinal = 0; ordinal < actual.size(); ++ordinal) {
                assert(actual[ordinal].id == expected.records[ordinal].id);
                assert(actual[ordinal].timestampMillis == expected.records[ordinal].timestampMillis);
                assert(actual[ordinal].type == expected.records[ordinal].type);
                assert(actual[ordinal].flags == expected.records[ordinal].flags);
                assert(actual[ordinal].payload == expected.records[ordinal].payload);
            }
        } else {
            assert(status != GARDE_LOG_OK && verification.ok == 0);
            assert(garde_log_issue_kind_name(verification.issue_kind) == entry.expectedError);
            bool rejected = false;
            try {
                gardelogstore::GardeLogStore store(directory.string(), "store");
                rejected = !store.verify();
            } catch (const gardelogstore::GardeLogError&) {
                rejected = true;
            }
            assert(rejected);
        }
    }
}

}  // namespace

int main() {
    verifySharedVectors();

    const auto basic = std::filesystem::path(GARDE_LOG_TEST_VECTORS) / "basic";
    gardelogstore::GardeLogStore store(basic.string(), "store");
    assert(store.readById(1).has_value());
    assert(store.readById(1)->payload == std::vector<std::uint8_t>({'h', 'e', 'l', 'l', 'o'}));
    assert(!store.readById(99).has_value());
    assert(store.readLast(1).front().id == 2);

    bool unsafeRejected = false;
    try {
        gardelogstore::GardeLogStore unsafe(basic.string(), "../store");
    } catch (const gardelogstore::GardeLogError&) {
        unsafeRejected = true;
    }
    assert(unsafeRejected);
    return 0;
}
