# Rust/JNI bridge is invoked via System.loadLibrary + external fun;
# keep the bridge class so release shrinking can never rename it away.
-keep class com.dwicao.multitimer.NativeBridge { *; }
