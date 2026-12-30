# ReadMee ProGuard rules

# Keep sherpa-onnx native JNI classes
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keepclasseswithmembernames class com.k2fsa.sherpa.onnx.** { <native> *; }

# Keep OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class okhttp3.** { *; }

# Keep PdfBox
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**

# Keep Room entities
-keep class com.readmee.app.data.local.** { *; }

# Keep data models
-keep class com.readmee.app.data.model.** { *; }

# Keep enum values (used for voice/speed pickers)
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep Kotlin coroutines
-dontwarn kotlinx.coroutines.**

# Keep ONNX runtime
-dontwarn com.microsoft.onnxruntime.**
-keep class com.microsoft.onnxruntime.** { *; }

# Text recognition JNI bridge (src/main/cpp/onnx_model.c)
-keepclasseswithmembernames class com.readmee.app.ocr.OnnxModel** { native <methods>; }

# jsoup: optional regex engine
-dontwarn com.google.re2j.**
