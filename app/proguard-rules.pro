# MediaPipe's native code finds these classes and members by name.
-keep class com.google.mediapipe.framework.** { *; }
-keep class com.google.mediapipe.tasks.core.** { *; }

# The logging library finds its caller by looking for its own class names on the stack.
-keep class com.google.common.flogger.** { *; }

# Protocol buffers read their own fields by name.
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }

# Mentioned by libraries but never used on Android.
-dontwarn javax.lang.model.**
-dontwarn com.google.auto.value.**
-dontwarn com.google.mediapipe.proto.**
