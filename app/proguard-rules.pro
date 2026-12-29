-keep class com.hindidub.app.asr.TinyAsrNative { *; }

## Rules for NewPipeExtractor
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**

## Rules for sherpa-onnx & piper-phonemize
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class com.github.csukuangfj.piper.phonemize.** { *; }
