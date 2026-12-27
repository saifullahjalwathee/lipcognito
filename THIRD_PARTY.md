# What Lipcognito is built on

Lipcognito's own code is under the MIT licence, see the file LICENSE. It uses the parts below, which keep their own licences.

- Face Landmarker model (face_landmarker.task), by Google. Apache 2.0.
- Selfie multiclass segmentation model (face_parts.tflite), by Google. Apache 2.0. Changed: its weights are stored as 8-bit numbers to make it smaller, see tools/compress_model.py.
- MediaPipe Tasks, by Google. Apache 2.0. Changed: the library it reports usage figures with is left out.
- LiteRT, by Google. Apache 2.0.
- AndroidX, Jetpack Compose, CameraX and Material 3, by the Android Open Source Project. Apache 2.0.
- Kotlin and kotlinx.coroutines, by JetBrains and contributors. Apache 2.0.
- Guava, Flogger, Dagger, and the JSpecify, Error Prone and J2ObjC annotations, by Google and contributors. Apache 2.0.
- Checker Framework annotations, by the Checker Framework developers. MIT.
- Protocol Buffers, by Google. BSD 3-Clause.

The app shows this list under Settings, followed by the full texts that MediaPipe and LiteRT ship for everything they contain. MediaPipe's text says that it sends metrics to Google. In Lipcognito the part that sends them is gone, and the app has no internet permission.
