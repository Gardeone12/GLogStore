cmake_minimum_required(VERSION 3.16)
project(gardelogstore_cpp LANGUAGES C CXX)

if(NOT TARGET gardelogstore_c)
    add_subdirectory(
        "${CMAKE_CURRENT_LIST_DIR}/../c-api"
        "${CMAKE_CURRENT_BINARY_DIR}/c-api"
        EXCLUDE_FROM_ALL
    )
endif()

add_library(gardelogstore_cpp STATIC src/GardeLogStore.cpp)
include(GNUInstallDirs)
add_library(GardeLogStore::cpp ALIAS gardelogstore_cpp)
set_target_properties(gardelogstore_cpp PROPERTIES EXPORT_NAME cpp)
target_include_directories(gardelogstore_cpp PUBLIC
    "$<BUILD_INTERFACE:${CMAKE_CURRENT_SOURCE_DIR}/include>"
    "$<INSTALL_INTERFACE:${CMAKE_INSTALL_INCLUDEDIR}>")
target_compile_features(gardelogstore_cpp PUBLIC cxx_std_17)
target_link_libraries(gardelogstore_cpp PUBLIC gardelogstore_c)
if(MSVC)
    target_compile_options(gardelogstore_cpp PRIVATE /W4 /WX)
else()
    target_compile_options(gardelogstore_cpp PRIVATE -Wall -Wextra -Wpedantic -Werror)
endif()

if(CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR)
    include(CTest)
endif()
if((GLOGSTORE_BUILD_TESTS OR CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR) AND BUILD_TESTING)
    add_executable(gardelogstore_cpp_test tests/GardeLogStoreTest.cpp)
    target_link_libraries(gardelogstore_cpp_test PRIVATE gardelogstore_cpp)
    target_compile_definitions(
        gardelogstore_cpp_test
        PRIVATE GARDE_LOG_TEST_VECTORS="../../test-vectors"
    )
    add_test(NAME gardelogstore_cpp_test COMMAND gardelogstore_cpp_test)
    set_tests_properties(
        gardelogstore_cpp_test
        PROPERTIES WORKING_DIRECTORY "${CMAKE_CURRENT_SOURCE_DIR}"
    )
endif()
