cmake_minimum_required(VERSION 3.16)
project(gardelogstore_cli LANGUAGES C CXX)

if(NOT TARGET gardelogstore_cpp)
    add_subdirectory(
        "${CMAKE_CURRENT_LIST_DIR}/../cpp-wrapper"
        "${CMAKE_CURRENT_BINARY_DIR}/cpp-wrapper"
    )
endif()

add_executable(gardelogstore-cli src/gardelogstore_cli.cpp)
target_compile_features(gardelogstore-cli PRIVATE cxx_std_17)
target_link_libraries(gardelogstore-cli PRIVATE gardelogstore_cpp)

if(GLOGSTORE_INSTALL)
    if(UNIX AND BUILD_SHARED_LIBS)
        file(RELATIVE_PATH _glog_libdir "${CMAKE_INSTALL_FULL_BINDIR}" "${CMAKE_INSTALL_FULL_LIBDIR}")
        if(APPLE)
            set(_glog_origin "@loader_path")
        else()
            set(_glog_origin "$ORIGIN")
        endif()
        set_target_properties(gardelogstore-cli PROPERTIES INSTALL_RPATH "${_glog_origin}/${_glog_libdir}")
    endif()
    install(TARGETS gardelogstore-cli RUNTIME DESTINATION "${CMAKE_INSTALL_BINDIR}")
endif()
