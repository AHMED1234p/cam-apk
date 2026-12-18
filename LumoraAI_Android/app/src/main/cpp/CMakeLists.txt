cmake_minimum_required(VERSION 3.22.1)
project(lumora_hdr LANGUAGES CXX)

add_library(
    lumora_hdr
    SHARED
    native_hdr.cpp
)

target_compile_features(lumora_hdr PRIVATE cxx_std_17)
target_compile_options(lumora_hdr PRIVATE -Wall -Wextra -Werror=return-type)
