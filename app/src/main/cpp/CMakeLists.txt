cmake_minimum_required(VERSION 3.22.1)
project(readmee_ocr C)

# ONNX Runtime itself comes from sherpa-onnx's libonnxruntime.so, found at run time with dlsym.
add_library(readmee_ocr SHARED onnx_model.c)
target_include_directories(readmee_ocr PRIVATE include)
target_compile_options(readmee_ocr PRIVATE -O2 -Wall -Werror)
target_link_libraries(readmee_ocr dl)
target_link_options(readmee_ocr PRIVATE "-Wl,-z,max-page-size=16384")
