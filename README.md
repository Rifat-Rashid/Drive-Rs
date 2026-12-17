# DriveRS Android

![A Pagani Huayra on the beach in Free Roam, with the ocean, driving controls, minimap and rearview mirror visible](screenshots/coast.png)

*Free Roam on the Pixel 10 emulator with Enhanced graphics and the local content pack.*

## Build and run

Open the repository root in Android Studio. Install Android SDK 37, Android NDK 28.2.13676358 and CMake 3.22.1 through the SDK Manager. Gradle uses a JDK 25 daemon and compiles the application sources for Java 11. The initial build fetches the pinned libGDX 1.14.2 and PhysX 4.1.1 dependencies, including a 221 MB archive verified by CMake.

Use `./gradlew :app:assembleDebug :app:testDebugUnitTest` or `gradlew.bat :app:assembleDebug :app:testDebugUnitTest` on Windows. Run the app module on an OpenGL ES 3 device with ARM64 or x86_64 and API 24 or newer. The app has no network requirement.

A clean checkout runs the native suspension test. Tap to repeat it. The green line shows body height and the amber line shows reported wheel load. The test uses a synthetic one-tonne body on a plane to validate the JNI and rendering paths.

Driving requires a separate compatible content pack in `app/src/main/assets/local/`. The project does not distribute vehicle data, game assets or signing keys. The package ID is `com.genius.drivers`. Build outputs are under `app/build/outputs/`.

The Android layer hosts libGDX. Physics runs at 100 Hz on the simulation thread with a positive-Z forward axis. Only the renderer converts to the negative-Z camera frame. Native third-party notices are packaged with the application.

## Driving with a Windows keyboard

Enable hardware keyboard input on the `Pixel_10` AVD. With that emulator closed, run `powershell -NoProfile -File .\Start-DrivePixel.ps1` from the project root. Select the running device in Android Studio and run the app. Click inside the standalone emulator window to give it keyboard focus.

Hold **W** to accelerate or **S** to brake and reverse. Hold **A** or **D** at the same time to steer. The launcher enables `QtRawKeyboardInput` so Android receives each press and release independently. Use the launcher again after closing the emulator. The embedded Android Studio window uses a different keyboard input path.
