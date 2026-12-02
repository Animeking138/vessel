# libVLC reaches its JNI layer through reflection-like native registration.
-keep class org.videolan.libvlc.** { *; }
-dontwarn org.videolan.libvlc.**
