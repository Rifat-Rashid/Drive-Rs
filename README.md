# DriveRS Android

![A Pagani Huayra on the beach in Free Roam, with the ocean, driving controls, minimap and rearview mirror visible](screenshots/coast.png)

*Free Roam on the Pixel 10 emulator with Enhanced graphics and the local content pack.*

## Build and run

Open the repository root in Android Studio. Install Android SDK 37, Android NDK 28.2.13676358 and CMake 3.22.1 through the SDK Manager. Gradle uses a JDK 25 daemon and compiles the application sources for Java 11. The initial build fetches the pinned libGDX 1.14.2 and PhysX 4.1.1 dependencies, including a 221 MB archive verified by CMake.

Use `./gradlew :app:assembleDebug :app:testDebugUnitTest` or `gradlew.bat :app:assembleDebug :app:testDebugUnitTest` on Windows. Run the app module on an OpenGL ES 3 device with ARM64 or x86_64 and API 24 or newer. The app has no network requirement.

A clean checkout runs the native suspension test. Tap to repeat it. The green line shows body height and the amber line shows reported wheel load. The test uses a synthetic one-tonne body on a plane to validate the JNI and rendering paths.

Driving requires a separate compatible content pack in `app/src/main/assets/local/`. The project does not distribute vehicle data, game assets or signing keys. The package ID is `com.genius.drivers`. Build outputs are under `app/build/outputs/`.

The Android layer hosts libGDX. Physics runs at 100 Hz on the simulation thread with a positive-Z forward axis. Only the renderer converts to the negative-Z camera frame. Native third-party notices are packaged with the application.

## Enhanced scenery

With a compatible driving pack, select **Enhanced** in Options and open **Scenery**. Realistic scenery defaults to detailed terrain and trees, High grass, wind and bending around the car. Low, Medium and High use the same plant positions. Lower levels draw fewer clumps and fade them closer to the camera.

Choose **Standard** in Scenery to return to the earlier landscape while keeping your **Roads** settings. Legacy retains its original rendering. New grass is decorative and has no collision or grip effect. Packs without meadow masks use the previous roadside grass where available.

## Free Roam waypoints

Tap the bottom-left minimap to open the full map. If the minimap is off, tap **MAP** at the top right. **Double-tap** a spot to set or move your waypoint. **Hold** anywhere on the map for about half a second to clear it. A single tap still selects an event.

The minimap shows the pink marker and straight-line distance. When the destination is beyond the minimap, an arrow at the edge points toward it. You can keep one waypoint for the current session.

## Driving with a Windows keyboard

Enable hardware keyboard input on the `Pixel_10` AVD. With that emulator closed, run `powershell -NoProfile -File .\Start-DrivePixel.ps1` from the project root. Select the running device in Android Studio and run the app. Click inside the standalone emulator window to give it keyboard focus.

Hold **W** to accelerate or **S** to brake and reverse. Hold **A** or **D** at the same time to steer. The launcher enables `QtRawKeyboardInput` so Android receives each press and release independently. Use the launcher again after closing the emulator. The embedded Android Studio window uses a different keyboard input path.

## Riviera

With the driving and Alpine packs installed, open the map and tap **RIVIERA**. Select a stop, then choose **GET DIRECTIONS** or **FAST TRAVEL**. The sheet switches automatically when you drive into the region. To reach it on the road, take any of the three tunnels on the original southern edge or the bridge south from Livigno. The same roads, collision surfaces and traffic routes are available in Legacy and Enhanced.

This fictional Mediterranean region covers 20 × 9 km. The ground mesh measures 145.03 km² above mean sea level. The remaining 34.97 km² includes the sea and harbour basins. Its 365.07 km of roads include a divided motorway, cliffside viaduct and 270 multiway junctions.

| Stop | Drive |
| --- | --- |
| Port Aurelia | Take the casino streets down to the marina and waterfront terraces. |
| Porto Stella | Follow the old fishing harbour past the bell tower and moored boats. |
| Via Costiera | Cross the ten stone arches by the lighthouse. Continue west for the coastal tunnel and Lido del Sole beach. |
| Monte Rosso | Follow the switchbacks down from the high country. |
| Vigneti | Explore the estate roads and vine rows. Look for Castello delle Vigne on the western ridge. |
| Autostrada | Follow the green through signs along the 19.51 km motorway. Blue signs mark exits. |

To exercise installed crossings, stops and longer drives, install both debug APKs and run the following on your selected test device.

```sh
adb shell am instrument -w -e rivieraDrive 1 -e class com.genius.drivers.rendering.RivieraDriveTest com.genius.drivers.test/androidx.test.runner.AndroidJUnitRunner
```

## Alpine Winter

With the optional Alpine pack installed, both graphics modes show snow at high elevations and reduce grip per wheel. Enhanced adds drifting snowfall, changing visibility, icy patches, thaw, powder trails and snow on the car and windshield. The weather changes as you climb and as the forecast advances.

To preview a snowstorm at Stelvio on a debug build, replace `SERIAL` with the emulator ID and run the following command. The preview leaves the driving profile unchanged.

```text
adb -s SERIAL shell am start -S -n com.genius.drivers/.MainActivity --es run alpine-stelvio --ef weather 108
```

For repeatable physics checks, install the debug test APK too. Run `AlpineDriveTest` with `-e alpineDrive winter` for the downhill braking comparison or `-e alpineDrive wintercourse` for the full Alpine sprint under maximum snow and ice. Both write summary and trace CSV files to the app's private files directory.

## World regression checks

With a compatible local driving pack, build `:app:assembleDebug` and `:app:assembleDebugAndroidTest` and install both APKs on the same emulator. The full-course test uses a temporary profile. Replace `SERIAL` with the device ID from `adb devices`.

```text
adb -s SERIAL shell am instrument -w -e allCourses true -e class com.genius.drivers.rendering.WorldRaceDriveTest com.genius.drivers.test/androidx.test.runner.AndroidJUnitRunner
```

Two opt-in instrumentation tests accept headerless CSV files in the debug app's private files directory. Run the same command with the indicated argument and test class in place of `-e allCourses true` and `WorldRaceDriveTest`.

| Test | Argument | Input | Output |
| --- | --- | --- | --- |
| `WorldAuditTest` | `-e worldAudit 1` | `world-plan.csv` with ID, Enhanced flag, X, Z, eye height, yaw, pitch, weather time, race flag, approach distance and optional absolute eye Y | `world-audit.bin` with camera metadata, color, static draw IDs and depth |
| `WorldDriveAuditTest` | `-e worldDrive 1` | `drives.csv` with route ID, X, Y, Z, heading, weather time, target displacement and optional grass preset | `drive-frames.csv` and chase, orbit and finish screenshots |

Use metres and degrees in simulation coordinates and 0 or 1 for flags. The camera test forces a small render surface for repeatable captures. Measure driving frame times with the drive test.

The optional eighth column of the drive test selects Standard (-1) or Realistic with Low (0), Medium (1) or High (2) grass. It also enables CPU timing for grass collection and submission. These settings apply only to the test session.

For draw counts, add `-e glStats 1` to a `WorldAuditTest` run. Each camera record then includes GL calls, draw calls, texture bindings and the vertex count reported by libGDX. Add `-e terrainStats 1` alongside it to count batches hidden by terrain. Use the same camera plan for both builds and turn profiling off when comparing frame times. GL interception adds overhead.
