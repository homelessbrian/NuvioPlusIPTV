cmake_minimum_required(VERSION 3.22.1)
project(themeprint C)

add_library(themeprint SHARED jni.c shazam_file.c themeprint.c themeprint_find.c pffft/pffft.c)
target_include_directories(themeprint PRIVATE include)
# The work is all in here, so it is optimized in debug builds too.
target_compile_options(themeprint PRIVATE -std=gnu11 -O2 -fvisibility=hidden)
if (ANDROID_ABI STREQUAL "armeabi-v7a")
    target_compile_options(themeprint PRIVATE -mfpu=neon)
endif()
target_link_options(themeprint PRIVATE "-Wl,-z,max-page-size=16384")
target_link_libraries(themeprint m)
