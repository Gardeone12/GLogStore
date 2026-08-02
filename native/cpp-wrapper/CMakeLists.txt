cmake_minimum_required(VERSION 3.16)
project(gardelogstore_cpp LANGUAGES CXX)

if(NOT TARGET gardelogstore_c)
    set(GARDE_LOG_C_API_BUILD_TESTS OFF CACHE BOOL "Build nested C API tests" FORCE)
    add_subdirectory(
        "${CMAKE_CURRENT_LIST_DIR}/../c-api"
        "${CMAKE_CURRENT_BINARY_DIR}/c-api"
        EXCLUDE_FROM_ALL
    )
endif()

add_library(gardelogstore_cpp STATIC src/GardeLogStore.cpp)
target_include_directories(gardelogstore_cpp PUBLIC include)
target_compile_features(gardelogstore_cpp PUBLIC cxx_std_17)
target_link_libraries(gardelogstore_cpp PUBLIC gardelogstore_c)
if(MSVC)
    target_compile_options(gardelogstore_cpp PRIVATE /W4 /WX)
else()
    target_compile_options(gardelogstore_cpp PRIVATE -Wall -Wextra -Wpedantic -Werror)
endif()

include(CTest)
if(BUILD_TESTING)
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
