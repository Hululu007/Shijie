cmake_minimum_required(VERSION 3.22.1)
project(node_bridge)

add_library(node_bridge SHARED node_bridge.cpp)

find_library(log-lib log)
target_link_libraries(node_bridge ${log-lib} dl)
