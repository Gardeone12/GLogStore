cmake_minimum_required(VERSION 3.16)
project(gardelogstore_c LANGUAGES C)
include(GNUInstallDirs)

add_library(gardelogstore_c src/garde_log.c)
add_library(GardeLogStore::c ALIAS gardelogstore_c)
set_target_properties(gardelogstore_c PROPERTIES EXPORT_NAME c
    C_STANDARD 99 C_STANDARD_REQUIRED YES C_EXTENSIONS NO POSITION_INDEPENDENT_CODE YES)
if(DEFINED GardeLogStore_VERSION)
    set_target_properties(gardelogstore_c PROPERTIES
        VERSION "${GardeLogStore_VERSION}" SOVERSION "${GardeLogStore_VERSION_MAJOR}")
endif()
target_include_directories(gardelogstore_c PUBLIC
    "$<BUILD_INTERFACE:${CMAKE_CURRENT_SOURCE_DIR}/include>"
    "$<INSTALL_INTERFACE:${CMAKE_INSTALL_INCLUDEDIR}>")
if(WIN32)
    if(BUILD_SHARED_LIBS)
        target_compile_definitions(gardelogstore_c PRIVATE GARDE_LOG_EXPORTS)
    else()
        target_compile_definitions(gardelogstore_c PUBLIC GARDE_LOG_STATIC)
    endif()
elseif(UNIX)
    target_compile_definitions(gardelogstore_c PRIVATE _FILE_OFFSET_BITS=64 _POSIX_C_SOURCE=200809L)
endif()
if(MSVC)
    # MSVC deprecates the portable C file APIs used by the reader (C4996).
    target_compile_definitions(gardelogstore_c PRIVATE _CRT_SECURE_NO_WARNINGS)
    target_compile_options(gardelogstore_c PRIVATE /W4 /WX)
else()
    target_compile_options(gardelogstore_c PRIVATE -Wall -Wextra -Wpedantic -Werror)
endif()

if(CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR)
    include(CTest)
endif()
option(GARDE_LOG_C_API_BUILD_TESTS "Build C API tests" ON)
if((GLOGSTORE_BUILD_TESTS OR CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR) AND BUILD_TESTING AND GARDE_LOG_C_API_BUILD_TESTS)
    add_executable(gardelogstore_c_test tests/garde_log_test.c)
    target_link_libraries(gardelogstore_c_test PRIVATE gardelogstore_c)
    target_compile_definitions(
        gardelogstore_c_test
        PRIVATE GARDE_LOG_TEST_VECTORS="../../test-vectors"
    )
    add_test(NAME gardelogstore_c_test COMMAND gardelogstore_c_test)
    set_tests_properties(
        gardelogstore_c_test
        PROPERTIES WORKING_DIRECTORY "${CMAKE_CURRENT_SOURCE_DIR}"
    )
endif()
