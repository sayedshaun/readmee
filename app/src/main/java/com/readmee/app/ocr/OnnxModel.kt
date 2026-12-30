package com.readmee.app.ocr

import java.io.Closeable
import java.io.File

/**
 * One ONNX model with a single float input and output, run through the ONNX Runtime that
 * sherpa-onnx already bundles (see src/main/cpp/onnx_model.c).
 */
class OnnxModel(file: File, threads: Int) : Closeable {

    class Output(val values: FloatArray, val shape: LongArray)

    private var handle = nativeOpen(file.path, threads)

    fun run(input: FloatArray, shape: LongArray): Output {
        check(handle != 0L) { "Model is closed" }
        val packed = LongArray(8)
        val values = nativeRun(handle, input, shape, packed)
        return Output(values, packed.copyOfRange(1, 1 + packed[0].toInt()))
    }

    @Synchronized
    override fun close() {
        if (handle != 0L) nativeClose(handle)
        handle = 0L
    }

    private companion object {
        init {
            System.loadLibrary("onnxruntime")
            System.loadLibrary("readmee_ocr")
        }

        @JvmStatic external fun nativeOpen(path: String, threads: Int): Long

        @JvmStatic external fun nativeRun(handle: Long, input: FloatArray, shape: LongArray, outShape: LongArray): FloatArray

        @JvmStatic external fun nativeClose(handle: Long)
    }
}
