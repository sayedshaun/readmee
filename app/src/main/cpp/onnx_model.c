// A minimal JNI bridge to the ONNX Runtime C API for text recognition.
//
// sherpa-onnx already ships ONNX Runtime (libonnxruntime.so) for the voices. Rather than
// bundling a second runtime with its own Java bindings, OCR reaches the same library
// through dlsym, so the app carries one runtime and no version pin between the two.

#include <dlfcn.h>
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "onnxruntime_c_api.h"

typedef struct {
    OrtSession *session;
    char *input_name;
    char *output_name;
} Model;

static const OrtApi *api = NULL;
static OrtEnv *env = NULL;

static void throw_java(JNIEnv *jni, const char *message) {
    jclass cls = (*jni)->FindClass(jni, "java/lang/IllegalStateException");
    if (cls) (*jni)->ThrowNew(jni, cls, message);
}

/** Throws and returns 1 when [status] is an error. */
static int failed(JNIEnv *jni, OrtStatus *status) {
    if (!status) return 0;
    char message[512];
    snprintf(message, sizeof message, "ONNX Runtime: %s", api->GetErrorMessage(status));
    api->ReleaseStatus(status);
    throw_java(jni, message);
    return 1;
}

static int ensure_runtime(JNIEnv *jni) {
    if (env) return 1;
    void *lib = dlopen("libonnxruntime.so", RTLD_NOW | RTLD_GLOBAL);
    if (!lib) { throw_java(jni, "ONNX Runtime library not found"); return 0; }
    typedef const OrtApiBase *(*GetApiBase)(void);
    GetApiBase get_base = (GetApiBase) dlsym(lib, "OrtGetApiBase");
    if (!get_base) { throw_java(jni, "OrtGetApiBase not found"); return 0; }
    api = get_base()->GetApi(ORT_API_VERSION);
    if (!api) { throw_java(jni, "ONNX Runtime API version unsupported"); return 0; }
    if (failed(jni, api->CreateEnv(ORT_LOGGING_LEVEL_ERROR, "readmee-ocr", &env))) { env = NULL; return 0; }
    return 1;
}

static char *copy_name(OrtSession *session, size_t index, int input, JNIEnv *jni) {
    OrtAllocator *allocator;
    if (failed(jni, api->GetAllocatorWithDefaultOptions(&allocator))) return NULL;
    char *name = NULL;
    OrtStatus *status = input
        ? api->SessionGetInputName(session, index, allocator, &name)
        : api->SessionGetOutputName(session, index, allocator, &name);
    if (failed(jni, status)) return NULL;
    char *copy = strdup(name);
    api->ReleaseStatus(api->AllocatorFree(allocator, name));
    return copy;
}

static void release(Model *model) {
    if (!model) return;
    if (model->session) api->ReleaseSession(model->session);
    free(model->input_name);
    free(model->output_name);
    free(model);
}

JNIEXPORT jlong JNICALL
Java_com_readmee_app_ocr_OnnxModel_nativeOpen(JNIEnv *jni, jclass cls, jstring path, jint threads) {
    (void) cls;
    if (!ensure_runtime(jni)) return 0;
    OrtSessionOptions *options;
    if (failed(jni, api->CreateSessionOptions(&options))) return 0;
    if (failed(jni, api->SetIntraOpNumThreads(options, threads)) ||
        failed(jni, api->SetSessionGraphOptimizationLevel(options, ORT_ENABLE_ALL))) {
        api->ReleaseSessionOptions(options);
        return 0;
    }

    Model *model = calloc(1, sizeof(Model));
    const char *file = (*jni)->GetStringUTFChars(jni, path, NULL);
    OrtStatus *status = api->CreateSession(env, file, options, &model->session);
    (*jni)->ReleaseStringUTFChars(jni, path, file);
    api->ReleaseSessionOptions(options);
    if (failed(jni, status)) { model->session = NULL; release(model); return 0; }

    model->input_name = copy_name(model->session, 0, 1, jni);
    if (!model->input_name) { release(model); return 0; }
    model->output_name = copy_name(model->session, 0, 0, jni);
    if (!model->output_name) { release(model); return 0; }
    return (jlong) (intptr_t) model;
}

/**
 * Runs the model on one float tensor. The output's dimensions are written to [outShape]
 * (rank first, then each dimension); the values are returned.
 */
JNIEXPORT jfloatArray JNICALL
Java_com_readmee_app_ocr_OnnxModel_nativeRun(
    JNIEnv *jni, jclass cls, jlong handle, jfloatArray input, jlongArray shape, jlongArray outShape
) {
    (void) cls;
    Model *model = (Model *) (intptr_t) handle;
    jsize rank = (*jni)->GetArrayLength(jni, shape);
    jlong dims[8];
    if (rank > 8) { throw_java(jni, "Tensor rank too large"); return NULL; }
    (*jni)->GetLongArrayRegion(jni, shape, 0, rank, dims);
    int64_t dims64[8];
    for (int i = 0; i < rank; i++) dims64[i] = dims[i];

    OrtMemoryInfo *memory;
    if (failed(jni, api->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &memory))) return NULL;
    jsize count = (*jni)->GetArrayLength(jni, input);
    jfloat *data = (*jni)->GetFloatArrayElements(jni, input, NULL);
    OrtValue *tensor = NULL;
    OrtStatus *status = api->CreateTensorWithDataAsOrtValue(
        memory, data, (size_t) count * sizeof(float), dims64, (size_t) rank,
        ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &tensor);
    api->ReleaseMemoryInfo(memory);
    if (failed(jni, status)) { (*jni)->ReleaseFloatArrayElements(jni, input, data, JNI_ABORT); return NULL; }

    const char *inputs[] = {model->input_name};
    const char *outputs[] = {model->output_name};
    OrtValue *result = NULL;
    status = api->Run(model->session, NULL, inputs, (const OrtValue *const *) &tensor, 1, outputs, 1, &result);
    api->ReleaseValue(tensor);
    (*jni)->ReleaseFloatArrayElements(jni, input, data, JNI_ABORT);
    if (failed(jni, status)) return NULL;

    jfloatArray values = NULL;
    OrtTensorTypeAndShapeInfo *info = NULL;
    if (!failed(jni, api->GetTensorTypeAndShape(result, &info))) {
        size_t out_rank = 0, elements = 0;
        int64_t out_dims[8] = {0};
        int bad = failed(jni, api->GetDimensionsCount(info, &out_rank))
            || failed(jni, api->GetTensorShapeElementCount(info, &elements));
        if (!bad && out_rank > 7) { throw_java(jni, "Output rank too large"); bad = 1; }
        if (!bad) bad = failed(jni, api->GetDimensions(info, out_dims, out_rank));
        api->ReleaseTensorTypeAndShapeInfo(info);
        if (bad) { api->ReleaseValue(result); return NULL; }

        jlong packed[8];
        packed[0] = (jlong) out_rank;
        for (size_t i = 0; i < out_rank; i++) packed[i + 1] = out_dims[i];
        (*jni)->SetLongArrayRegion(jni, outShape, 0, (jsize) (out_rank + 1), packed);

        float *out = NULL;
        if (!failed(jni, api->GetTensorMutableData(result, (void **) &out))) {
            values = (*jni)->NewFloatArray(jni, (jsize) elements);
            if (values) (*jni)->SetFloatArrayRegion(jni, values, 0, (jsize) elements, out);
        }
    }
    api->ReleaseValue(result);
    return values;
}

JNIEXPORT void JNICALL
Java_com_readmee_app_ocr_OnnxModel_nativeClose(JNIEnv *jni, jclass cls, jlong handle) {
    (void) jni;
    (void) cls;
    release((Model *) (intptr_t) handle);
}
