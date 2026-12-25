# Only used with -PtestRelease: the tests call these directly. MediaPipe is still shrunk as usual,
# because that is where shrinking can break the app.
-keep class app.lipstick.tryon.** { *; }
-keep class androidx.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-ignorewarnings
