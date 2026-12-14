cmake_minimum_required(VERSION 3.16)
project(glog_c LANGUAGES C)
include(GNUInstallDirs)

add_library(glog_c src/glog.c)
add_library(Glog::c ALIAS glog_c)
set_target_properties(glog_c PROPERTIES EXPORT_NAME c
    C_STANDARD 99 C_STANDARD_REQUIRED YES C_EXTENSIONS NO POSITION_INDEPENDENT_CODE YES)
if(DEFINED Glog_VERSION)
    set_target_properties(glog_c PROPERTIES
        VERSION "${Glog_VERSION}" SOVERSION "${Glog_VERSION_MAJOR}")
endif()
target_include_directories(glog_c PUBLIC
    "$<BUILD_INTERFACE:${CMAKE_CURRENT_SOURCE_DIR}/include>"
    "$<INSTALL_INTERFACE:${CMAKE_INSTALL_INCLUDEDIR}>")
if(WIN32)
    if(BUILD_SHARED_LIBS)
        target_compile_definitions(glog_c PRIVATE GLOG_EXPORTS)
    else()
        target_compile_definitions(glog_c PUBLIC GLOG_STATIC)
    endif()
elseif(UNIX)
    target_compile_definitions(glog_c PRIVATE _FILE_OFFSET_BITS=64 _POSIX_C_SOURCE=200809L)
endif()
if(MSVC)
    # MSVC deprecates the portable C file APIs used by the reader (C4996).
    target_compile_definitions(glog_c PRIVATE _CRT_SECURE_NO_WARNINGS)
    target_compile_options(glog_c PRIVATE /W4 /WX)
else()
    target_compile_options(glog_c PRIVATE -Wall -Wextra -Wpedantic -Werror)
endif()

if(CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR)
    include(CTest)
endif()
option(GLOG_C_API_BUILD_TESTS "Build C API tests" ON)
if((GLOG_BUILD_TESTS OR CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR) AND BUILD_TESTING AND GLOG_C_API_BUILD_TESTS)
    add_executable(glog_c_test tests/glog_test.c)
    target_link_libraries(glog_c_test PRIVATE glog_c)
    target_compile_definitions(
        glog_c_test
        PRIVATE GLOG_TEST_VECTORS="../../test-vectors"
    )
    add_test(NAME glog_c_test COMMAND glog_c_test)
    set_tests_properties(
        glog_c_test
        PROPERTIES WORKING_DIRECTORY "${CMAKE_CURRENT_SOURCE_DIR}"
    )
endif()
