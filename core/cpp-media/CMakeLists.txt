cmake_minimum_required(VERSION 3.22.1)
project("tygram_media")

add_library(tygram_media SHARED media_processor.cpp)
find_library(log-lib log)
target_link_libraries(tygram_media ${log-lib})
