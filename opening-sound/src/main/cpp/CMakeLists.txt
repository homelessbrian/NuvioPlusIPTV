cmake_minimum_required(VERSION 3.22.1)
project(nuvio_openings C)

file(GLOB OLAF olaf/*.c)
add_library(nuvio_openings SHARED jni.c olaf_find.c olaf_print.c pffft/pffft.c ${OLAF})
target_include_directories(nuvio_openings PRIVATE include olaf pffft)
# Olaf's work is all in here, so it is optimized in debug builds too.
target_compile_options(nuvio_openings PRIVATE -std=gnu11 -O2 -fvisibility=hidden)
if (ANDROID_ABI STREQUAL "armeabi-v7a")
    target_compile_options(nuvio_openings PRIVATE -mfpu=neon)
endif()
target_link_options(nuvio_openings PRIVATE "-Wl,-z,max-page-size=16384")
target_link_libraries(nuvio_openings m)
