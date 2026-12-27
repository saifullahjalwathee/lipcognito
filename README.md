# Lipcognito 💄

**Try on lipstick with your camera, completely offline. No ads, no telemetry, no uploads.**

Lipcognito is a private virtual lipstick try-on app for Android. Point the camera at your face, or pick a photo, and see how a shade looks on you. Everything happens on your phone. The app doesn't even have permission to use the internet.

[![Download for Android](docs/download.svg)](https://github.com/saifullahjalwathee/lipcognito/releases/latest/download/lipcognito.apk)

## Get it

1. On your phone, tap the button above or [download the newest version here](https://github.com/saifullahjalwathee/lipcognito/releases/latest/download/lipcognito.apk).
2. Open the file. The first time, Android asks whether your browser or file app may install apps.
3. Allow the camera when the app asks, and you're in.

Older versions and what changed are on the [Releases page](https://github.com/saifullahjalwathee/lipcognito/releases).

If you like to check: every release is signed with the same key, with this SHA-256 fingerprint:

`1f6804fb1e101f41c9fec0bb0f2ad442736327b89151474200f3d644e97d0c02`

Want updates without checking back here? [Obtainium](https://github.com/ImranR98/Obtainium) can watch this page for you. I also plan to bring Lipcognito to F-Droid in the middle of 2027, because F-Droid only takes apps that have been developed in public for at least six months.

## Why I made this

Most of the makeup apps I came across felt sketchy: full of ads, full of telemetry, and happy to send your selfie to some server you know nothing about.

Girls and women deserve privacy in the apps they use, and trying on a lipstick shouldn't cost you your photos. So I made this one.

- **No uploading your photo to an unknown server.** It gets worked on right there on your phone.
- **No telemetry.** The app doesn't report what you do, to me or to anyone else.
- **No ads.** Not even one.
- **No account.** Open it and start.

## What it does

- 💋 **Live lipstick try-on** with the front or back camera
- 🖼️ **Lipstick on a photo** from your gallery. Your original stays as it is
- 👯 **Works on groups**, up to 5 people live and everyone it finds in a photo
- 🎨 **24 shades and a colour picker**, so you can mix your own
- 🎚️ **A strength slider**, from barely there to full colour
- ✋ **Skips hands and cups**, so the lipstick stays on your lips and off your fingers
- 📸 **Saves the look** to your gallery when you want to keep it

## How can you be sure it's private?

You don't have to take my word for it. Android decides what an app may do, and an app without the internet permission can't go online by itself.

- **Check it on your phone:** open the app's info page in Settings and look at its permissions. You'll find the camera, and no network access.
- **Try it in airplane mode:** everything still works.
- **Check the code:** the build stops with an error if anything, even a library, tries to bring the internet permission back.

## Questions people ask

### Is there a lipstick try-on app that works offline?

Yes, this one. Lipcognito finds your lips and adds the colour on the phone itself, so it needs no Wi-Fi and no mobile data.

### Does Lipcognito upload my photos or my face?

No. It has no internet permission, so it can't send them anywhere. The live camera view isn't recorded either. A photo is only saved when you tap the button.

One thing to know: saved photos go to your phone's normal gallery. If you use a backup like Google Photos, that app may back them up, just like your other pictures.

### Does it have ads or tracking?

No ads, no analytics, no account. The face tracking library from Google normally reports usage figures back to Google. I left out the part that does that, so it isn't in the app at all.

### Can I try lipstick on a photo I already have?

Yes. Tap the picture button and choose one. The app only gets the photo you pick, not your whole gallery.

### Does it work with more than one person?

Yes. It paints up to 5 people live, and everyone it finds in a photo. Live view gets a bit less smooth in a group.

### Which phones does it work on?

Android 9 or newer, on a 64-bit ARM phone, which covers most phones from the last few years. So far I've only tested it on a OnePlus Nord 6, where it runs at about 30 frames a second.

### Is it on Google Play or F-Droid?

Not yet. For now, [download it here](https://github.com/saifullahjalwathee/lipcognito/releases/latest/download/lipcognito.apk). F-Droid is planned for the middle of 2027.

### Is it free?

Yes, and open source too. Use it, change it, share it.

## Good to know

- If your hand moves fast, it can still catch a bit of lipstick for a split second.
- Face masks, food and big beards haven't been tested yet.
- Screens and lighting change how colours look, so expect a good idea of the shade and not an exact match.

## Build it yourself

You need JDK 17 and the Android SDK (platform 37), with `ANDROID_HOME` pointing to it.

```
./gradlew assembleRelease
adb install app/build/outputs/apk/release/app-release.apk
```

On Windows, use `gradlew.bat`. Building needs the internet to fetch the libraries. The finished app doesn't.

Changed something? `./gradlew testDebugUnitTest` runs the tests that need no phone. For the rest, plug in a phone, open the app once, allow the camera, and run `./gradlew connectedDebugAndroidTest`. That removes the app from the phone when it's done.

## Built with

Kotlin, Jetpack Compose, CameraX, OpenGL ES and [MediaPipe](https://developers.google.com/edge/mediapipe/solutions/guide). The two models that find the lips and spot hands come from Google's MediaPipe. I compressed the second one to make the app smaller.

## Licence

Lipcognito is under the [MIT licence](LICENSE). The parts it's built on keep their own licences, listed in [THIRD_PARTY.md](THIRD_PARTY.md) and in the app under Settings.
