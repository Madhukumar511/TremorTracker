# Preserve ONNX Runtime Mobile JNI & reflection classes for R8 release shrinking
-keep class ai.onnxruntime.** { *; }
-keep interface ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Preserve Room entities, DAOs, and TypeConverters
-keep class com.vvce.tremortracker.data.local.** { *; }
-keep class com.vvce.tremortracker.data.model.** { *; }

# Preserve metadata attributes needed by Room and Coroutines
-keepattributes Signature,InnerClasses,EnclosingMethod
