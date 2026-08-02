cmake_minimum_required(VERSION 3.16)
project(gardelogstore_c LANGUAGES C)

set(GARDE_LOG_C_SOURCES src/garde_log.c)

add_library(gardelogstore_c STATIC ${GARDE_LOG_C_SOURCES})
add_library(gardelogstore_c_shared SHARED ${GARDE_LOG_C_SOURCES})
set_target_properties(gardelogstore_c_shared PROPERTIES OUTPUT_NAME gardelogstore_c)

function(garde_log_configure_target target)
    target_include_directories(
        ${target}
        PUBLIC
            $<BUILD_INTERFACE:${CMAKE_CURRENT_SOURCE_DIR}/include>
            $<INSTALL_INTERFACE:include>
    )
    set_target_properties(
        ${target}
        PROPERTIES
            C_STANDARD 99
            C_STANDARD_REQUIRED YES
            C_EXTENSIONS NO
            POSITION_INDEPENDENT_CODE YES
    )
    if(WIN32)
        if(${target} STREQUAL "gardelogstore_c_shared")
            target_compile_definitions(${target} PRIVATE GARDE_LOG_EXPORTS)
        else()
            target_compile_definitions(${target} PUBLIC GARDE_LOG_STATIC)
        endif()
    elseif(UNIX)
        # fseeko/ftello declarations and 64-bit off_t are POSIX features.
        target_compile_definitions(
            ${target}
            PRIVATE _FILE_OFFSET_BITS=64 _POSIX_C_SOURCE=200809L
        )
    endif()
    if(MSVC)
        target_compile_options(${target} PRIVATE /W4 /WX)
    else()
        target_compile_options(${target} PRIVATE -Wall -Wextra -Wpedantic -Werror)
    endif()
endfunction()

garde_log_configure_target(gardelogstore_c)
garde_log_configure_target(gardelogstore_c_shared)

include(CTest)
option(GARDE_LOG_C_API_BUILD_TESTS "Build C API tests" ON)
if(BUILD_TESTING AND GARDE_LOG_C_API_BUILD_TESTS)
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
