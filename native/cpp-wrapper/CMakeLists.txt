cmake_minimum_required(VERSION 3.16)
project(glog_cpp LANGUAGES C CXX)

if(NOT TARGET glog_c)
    add_subdirectory(
        "${CMAKE_CURRENT_LIST_DIR}/../c-api"
        "${CMAKE_CURRENT_BINARY_DIR}/c-api"
        EXCLUDE_FROM_ALL
    )
endif()

add_library(glog_cpp STATIC src/Glog.cpp)
include(GNUInstallDirs)
add_library(Glog::cpp ALIAS glog_cpp)
set_target_properties(glog_cpp PROPERTIES EXPORT_NAME cpp)
target_include_directories(glog_cpp PUBLIC
    "$<BUILD_INTERFACE:${CMAKE_CURRENT_SOURCE_DIR}/include>"
    "$<INSTALL_INTERFACE:${CMAKE_INSTALL_INCLUDEDIR}>")
target_compile_features(glog_cpp PUBLIC cxx_std_17)
target_link_libraries(glog_cpp PUBLIC glog_c)
if(MSVC)
    target_compile_options(glog_cpp PRIVATE /W4 /WX)
else()
    target_compile_options(glog_cpp PRIVATE -Wall -Wextra -Wpedantic -Werror)
endif()

if(CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR)
    include(CTest)
endif()
if((GLOG_BUILD_TESTS OR CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR) AND BUILD_TESTING)
    add_executable(glog_cpp_test tests/GlogTest.cpp)
    target_link_libraries(glog_cpp_test PRIVATE glog_cpp)
    target_compile_definitions(
        glog_cpp_test
        PRIVATE GLOG_TEST_VECTORS="../../test-vectors"
    )
    add_test(NAME glog_cpp_test COMMAND glog_cpp_test)
    set_tests_properties(
        glog_cpp_test
        PROPERTIES WORKING_DIRECTORY "${CMAKE_CURRENT_SOURCE_DIR}"
    )
endif()
