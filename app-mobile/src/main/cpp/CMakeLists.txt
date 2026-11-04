cmake_minimum_required(VERSION 3.22.1)
project(node_bridge)

add_library(node_bridge SHARED node_bridge.cpp)

find_library(log-lib log)
target_link_libraries(node_bridge ${log-lib} dl)

add_library(mobile_guard SHARED mobile_guard.cpp)
target_compile_options(mobile_guard PRIVATE -fvisibility=hidden)
target_compile_definitions(mobile_guard PRIVATE MOBILE_RELEASE_CERTIFICATE_SHA256="${MOBILE_RELEASE_CERTIFICATE_SHA256}")
target_compile_definitions(mobile_guard PRIVATE MOBILE_PAYLOAD_SEED="${MOBILE_PAYLOAD_SEED}")
