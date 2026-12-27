cmake_minimum_required(VERSION 3.22)
project(hear CXX C)
set(CMAKE_CXX_STANDARD 17)
add_compile_options(-ffile-prefix-map=${CMAKE_BINARY_DIR}=. -ffile-prefix-map=${CMAKE_SOURCE_DIR}=.)  # it says where it was in its errors: not whose Mac it was on
set(BUILD_SHARED_LIBS ON)
set(GGML_NATIVE OFF)
set(GGML_OPENMP OFF)
set(GGML_BACKEND_DL ON)
set(GGML_CPU_ALL_VARIANTS ON)  # what it calculates with is built for each kind of processor: hear.cpp loads the one the phone's is
set(WHISPER_BUILD_TESTS OFF)
set(WHISPER_BUILD_EXAMPLES OFF)
set(WHISPER_BUILD_SERVER OFF)
include(FetchContent)
FetchContent_Declare(whisper GIT_REPOSITORY https://github.com/ggml-org/whisper.cpp.git GIT_TAG 96ec4d9823e9d0211944172da35f9f29134af990  # v1.9.6
    PATCH_COMMAND git checkout -- . COMMAND git apply ${CMAKE_CURRENT_SOURCE_DIR}/whisper.patch)  # to not listen to the start twice, and be told as it goes
FetchContent_MakeAvailable(whisper)
add_library(hear SHARED hear.cpp)
target_link_libraries(hear whisper)
