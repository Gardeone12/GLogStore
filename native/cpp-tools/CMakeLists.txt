cmake_minimum_required(VERSION 3.16)
project(gardelogstore_cli LANGUAGES CXX)

add_subdirectory(
    "${CMAKE_CURRENT_LIST_DIR}/../cpp-wrapper"
    "${CMAKE_CURRENT_BINARY_DIR}/cpp-wrapper"
)

add_executable(gardelogstore-cli src/gardelogstore_cli.cpp)
target_compile_features(gardelogstore-cli PRIVATE cxx_std_17)
target_link_libraries(gardelogstore-cli PRIVATE gardelogstore_cpp)
