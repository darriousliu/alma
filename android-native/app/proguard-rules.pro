-keep class org.java_websocket.** { *; }
-dontwarn org.slf4j.**
-dontwarn org.java_websocket.**
-keep class org.commonmark.** { *; }
# sherpa-onnx: its JNI reads the config classes' fields by name.
-keep class com.k2fsa.sherpa.onnx.** { *; }
# RaTeX: native JNI entry points in libratex_ffi.so.
-keep class io.ratex.RaTeXEngine { *; }
