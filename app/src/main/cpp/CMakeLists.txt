cmake_minimum_required(VERSION 3.22.1)
project(matchcore CXX)

add_library(match_core SHARED match_core.cpp)

find_library(log-lib log)
target_link_libraries(match_core ${log-lib})

target_compile_options(match_core PRIVATE
        -O3 -ffast-math -funroll-loops)
# OpenMP：NDK 自带 libomp，行级并行
find_package(OpenMP)
if(OpenMP_CXX_FOUND)
    target_link_libraries(match_core OpenMP::OpenMP_CXX)
endif()
