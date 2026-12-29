# app/src/main/cpp/CMakeLists.txt
cmake_minimum_required(VERSION 3.22.1)
project(ciadpi C)

# Исходники ByeDPI лежат в app/src/main/cpp/byedpi (git submodule)
file(GLOB SRC ${CMAKE_CURRENT_SOURCE_DIR}/byedpi/*.c)
list(FILTER SRC EXCLUDE REGEX "win_service")

add_executable(ciadpi ${SRC})
target_compile_definitions(ciadpi PRIVATE _DEFAULT_SOURCE)
target_compile_options(ciadpi PRIVATE -O2)

# Собираем исполняемый файл под именем libciadpi.so, чтобы Gradle упаковал его в APK
set_target_properties(ciadpi PROPERTIES
    PREFIX "lib"
    OUTPUT_NAME "ciadpi"
    SUFFIX ".so"
    RUNTIME_OUTPUT_DIRECTORY "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}"
)
