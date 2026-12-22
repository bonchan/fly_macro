# FlyMacro

Android app that runs flight macros on DJI enterprise drones, to speed up manual power line
inspection. Examples: cross over the line, turn 180 degrees and stop; hold the current stick
position; follow a line from a KML. Later: scanning a wall in steps, and other uses.

## Where things are

| Folder | What it is |
|---|---|
| `macro-core/` | The shared logic. Pure Kotlin: no Android, no DJI. Tests run on the PC. |
| `app-standalone/` | Standalone app for the M300, on DJI MSDK 5.17. Package `com.nob.flymacro.standalone`. |
| `dji-uxsdk-5.17/` | Copy of DJI's UI kit: widgets, map and settings pages. Its `README.md` lists our few changes. |
| `../dji-sdk/Mobile-SDK-Android-V5-5.17.0/` | DJI's repo at tag V5.17.0. Reference only: never edit it. |

Planned, not created yet:
- `app-plugin/`: DJI Pilot plugin for the Matrice 4TD, on MSDK 5.21, with its own `dji-uxsdk-5.21/`.
- `../dji-sdk/Mobile-SDK-Android-V5-5.21.0/`: needed then, because 5.17 has no plugin samples.

### Reading macro-core
Package `com.nob.flymacro.core`:
- `drone/DroneState`: what a macro knows about the drone.
- `drone/MoveCommand`: a speed request relative to the nose (forward, right, up, turn).
- `drone/DroneLimits`: top speeds, and `clamp()`. Each app supplies its own values, those of DJI's normal mode.
- `drone/Sticks`: stick positions, and what they mean in each stick mode.
- `drone/SimulatedDrone`: simple physics for demo mode and for testing macros.
- `drone/SimulatedCamera`: where one camera of the simulated drone points. The drone has one, and demo mode adds another.
- `drone/LocalFrame`: coordinates to metres and back, and `Leg`, a straight piece of a line or route.
- `drone/Compass`: names of directions and the angle between two.
- `macro/FlightType`: what the pilot flies for: power lines, wall or odometer.
- `macro/MacroType`: `MacroCatalog` (the macros of each type of flight), and how a macro describes itself: name, settings,
  and `plan()`.
- `macro/Macro`: one flight of a macro. `macro/Steering` has the braking, correcting and turning they all share.
- `macro/MacroRunner`: runs one macro at a time and ends it when the pilot moves a stick.
- `macro/CrossLine`: crosses a line and turns 180 degrees. Works out the distance from the laser and the camera's tilt.
- `macro/FollowLine`: flies along the line the pilot selected, as far to its side as the drone is at the start. First it
  turns the nose: by default to see the line at the same angle as now, but ahead, because after crossing the camera looks
  back. It goes the way the photos were taken (`lines/Travel`), or where the nose leaned when the first macro started. It
  stops at the longest flight, at the pilot's usual one, or at a corner that is too sharp.
- `macro/LastFlights`: how far the pilot went the last times. The last photo before the next macro tells where a flight
  ended, because the macro may stop too soon and the pilot then moves on.
- `macro/FlyWall`: scans a wall of air, for gas: points A, B, C, then a rise, then C, B, A, with the nose into the
  wind. `ContinueWall` goes on with one that stopped, with the settings of now, and `GoToPoint` flies to one point at
  its own height. The three are a `WallFlight` along a different route. `StraightFlight` flies one straight line in
  any direction, and tells when the drone is stuck, for example at its own height limit.
- `wall/`: `Wall` has the pilot's points, the wind and the place to continue from, and saves them as text. It gives the
  points their letters, in the order of the path.
  `WallPasses` is the order of the points: where each pass goes, and when the wall ends.
- `lines/`: the lines and towers of KML and KMZ files. `KmlReader` reads them, `LineFolder` keeps the files, and `LineMap`
  knows what is hidden and selected. Selecting a line forgets the direction.
- `inspection/`: an `Inspection` is a copy of some lines plus the photos taken, and works out what is done. A photo counts
  for the closest line, wherever the camera looks, and `Coverage` says when the line between two photos is done. Photos at
  a tower shared by two lines count for both. `InspectionFolder` keeps each one in a text file that only grows, so there is
  no database. `Reports` makes the Excel and KML exports, `Workbook` writes Excel files.
- `odometer/`: `OdometerConfig` has the saved angles and laser distances, as text. `Recorder` starts and stops one camera
  and only believes what the camera reports, and `TwoRecorders` does it with both.
- `web/`: `WebServer` and `page.html` (in `resources`), to manage lines and inspections from a computer. Open pages
  hear about changes and about the end through `/api/changes`.

To add a macro: write its class with a companion that is its `MacroType`, like `CrossLine`, and add it to `MacroCatalog`.
Macros that only differ in their route can share a class, like those of the wall.
The manager, the buttons and the saved settings pick it up from there. Never change the id of a macro or a setting.
If it needs to know something new, add it to `Situation`. A type of flight can have none, like the odometer.

### Reading app-standalone
Package `com.nob.flymacro.standalone`:
- `FlyMacroApp`: unpacks DJI's SDK, then starts it. The order matters.
- `MainActivity`: first screen, with the connection status and a row of buttons for each type of flight. Ten taps on the
  title open `HiddenSettingsActivity` (demo mode, the name of the last controller button pressed, and when the app
  was built, to tell whether the controller has the latest build).
- `types/`: `FlightSetup` is what a type of flight adds to the app, and `FlightPart` what it adds to an open flight screen.
  `FlightInUse` remembers the type, so after a crash `MainActivity` goes back to its flight screen as soon as DJI's SDK is
  registered. It only counts after 5 seconds on that screen: one that crashes as it opens must not lock the pilot out.
- `dji/DjiConnection`: SDK start-up, registration and what is connected, as a `StateFlow<DjiStatus>`. `limitsOf()` has
  the top speed of each drone, 15 m/s when it is not known.
- `dji/SimulatorFlight`: flies macros on a real drone, only while DJI's simulator runs on it (both
  `KeyIsSimulatorStarted` and `SimulatorManager` must say so). It takes DJI's stick control for each macro, in velocity
  mode relative to the nose (`StickAxes`), and gives it back when the macro ends, a stick moves, pause is pressed, the
  simulator stops, the drone disconnects or DJI takes control back (`SimulatorGuard`). It keeps what DJI reports as it
  comes: `KeyManager.getValue` returned values that never changed. The real camera only sees the bench there, so the
  video shows `demo/SimulatedWorld` instead: the scene of the type of flight (`FlightSetup.simulatorScene`), seen from
  the simulated drone with the real cameras' angles, lens and zoom. The laser measures that scene. Photos taken in the
  simulator do not count in inspections.
- `flight/FlightActivity`: the flight screen, the same for every type of flight, based on DJI's `DefaultLayoutActivity`.
  `CameraViews` decides what the camera buttons offer from what the drone announces, and `CameraSwitcher` applies it to
  the video. A type of flight with `sideBySide` gets two large videos instead: the buttons, the zoom and DJI's widgets
  then work on the one the pilot chose (`CameraSwitcher.controlled`).
- `controller/SideButton`: the L1 to R3 buttons of the RC Plus controllers. L1 and L2 switch camera, L3 swaps the map,
  R1 to R3 do what the pilot chose in the manager. The Smart Controller Enterprise has none, so everything also has a
  button on screen: keep it that way. On screen they are stacked in the bottom corners, next to the controller's own, in the
  same order and without their names. Each keeps its place when it has nothing to do. `side_buttons_*` in `dimens.xml` line them up.
  `ThumbButton` is the small stick that DJI calls 5D: up and down jump to the next zoom. It reaches the app through DJI's
  SDK, not as a key.
- `macros/`: the macros manager (`MacrosActivity`), what a button can do (`ButtonAction`) and what the pilot chose
  (`MacroPreferences`). Each type of flight has its own buttons.
- `flight/MacroPanel`: the macro buttons, and the laser's target and distance in the centre of the video. `MacroDrone` is what
  flies them: the demo drone, or `SimulatorFlight`. A real drone outside DJI's simulator never flies a macro.
- `flight/Laser`: the camera's laser, always on, so there is no button for it. `LaserKeeper` decides when to ask the camera
  to turn it on, at most every 5 seconds. Without a laser (`hasLaser` in `dji/DjiCameras`) nothing about it shows.
- `flight/CameraZoom`: the zoom lens, also while the video shows the wide one. `ZoomGoal` has what the pilot asked for and
  what the camera has. `ZoomFrame` draws it over the wide video, like DJI Pilot: yellow until the lens gets there, then
  green. With the zoom lens there is DJI's zoom bar instead. Photos are 4:3 and videos 16:9, with both lenses, so the
  frame changes shape with the camera's mode.
- `flight/PitchButtons`: the buttons that tilt the camera to an exact angle, below the small video. Only power lines has
  them (`FlightSetup.hasPitchButtons`). The angles are fixed for now. `dji/DjiGimbal` turns any camera.
- `flight/OnMap`: what `LinesOnMap` and `WallOnMap` share: drawing on the map under DJI's, and taps on it.
- `flight/PhotoWatcher`: tells where the drone was at each photo, whoever took it. `PhotoCounter` decides what is a new
  photo, because DJI reports every file of it, and the last one again when the drone connects.
- `lines/`: what is only for power lines, and `PowerLines`, its `FlightSetup`. `LineStore` keeps the lines and what the
  pilot chose, and `InspectionStore` the inspections and which one gets the photos. `LinesActivity` manages both, and runs the web page, which stops when the pilot leaves that screen, after
  10 minutes without use, or if the drone flies.
- `lines/LinesOnMap`: draws the lines, the selected one solid and the others dashed, and selects the one tapped. Arrows
  show the direction, and green is what the inspection in use has done.
- `wall/`: what is only for the wall, and `WallScan`, its `FlightSetup`. `WallPanel` has the wind and the points over
  the video or the map, `WallOnMap` draws them, and `DronePlace` follows the drone for "+ Here", also a real one.
  `WallStore` saves the wall, and where a flight along it got, as soon as it reaches each point.
- `odometer/`: `Odometer`, its `FlightSetup`, has what is over the two videos and the buttons below them. `OdometerCamera`
  is one of the two cameras: its angles, laser and recording.
- `demo/`: demo mode. `DemoDrone` answers DJI's widgets in place of a drone, through `DJISDKModel.setSource()`.
  `DemoMode` refuses to start with a drone connected and ends when one connects. `DemoScene` is what the demo video draws
  and the demo laser measures, different for each type of flight. `DemoLandscape` is that of power lines: home next to
  the selected line, or a made-up line if there is none. With the pilot's lines, demo mode and DJI's simulator have all
  of them, also those the map hides, but only the towers within 1 km of the drone, chosen again as it flies, and the
  wires between them. A tower
  goes at each corner of a line, and others in between so that no span is longer than 300 m. `DemoWall` is that of the wall: a stack that leaks gas, which blows where the
  pilot set the wind, and a post for each point. Only there does the demo drone have a height limit. `DemoRoad` is that of
  the odometer: a road with boxes as cars, and a second camera on the drone. `Perspective` is the geometry of the demo
  video. The left dial tilts the camera and the right dial turns it. A switch in the hidden settings makes the second
  camera refuse to record.
- DJI's classes cannot run in tests on the PC (their jar is only for compiling), so logic worth testing must not use
  them: see `CameraViews`, with `dji/DjiCameras` translating.
- Implement every method of a DJI listener, even those with a default body. The SDK on the controller has no defaults,
  so a missing one crashes the app (`AbstractMethodError`), and neither the compiler nor lint warns about it.

To add a type of flight: add it to `FlightType` and `MacroCatalog`, and write its `FlightSetup`, like `PowerLines`. The
compiler then points to the rest: `FlightType.setup`, and the name under which its buttons are saved (`MacroPreferences`).
Give it its own package, and do not change `FlightActivity` or `MacroPanel` for it. Never change the id of a type.

### Reading DJI's sample
Under `SampleCode-V5/`:
- `android-sdk-v5-as/`: the project to open in Android Studio. `dependencies.gradle` has the SDK versions,
  `gradle.properties` has `AIRCRAFT_API_KEY`.
- `android-sdk-v5-sample/src/main/java/dji/sampleV5/aircraft/`:
  - `DJIAircraftApplication.kt`, `models/MSDKManagerVM.kt`: SDK start-up and registration
  - `models/VirtualStickVM.kt`, `pages/VirtualStickFragment.kt`: stick control
  - `pages/SimulatorFragment.kt`: simulator
- `Docs/Android_API/` (repo root): offline API reference.

## Rules
- `macro-core` never imports Android or DJI classes. Each app translates between DJI and the core.
- Build versions match DJI's 5.17 sample: Gradle 8.12, Android Gradle Plugin 8.7.0, Kotlin 2.1.0,
  compileSdk and targetSdk 35, minSdk 24. Decline Android Studio's upgrade offers.
- The M300's controller runs Android 7.1.2 (API 25), so avoid newer Java APIs such as `java.time`.
  `macro-core` is compiled on the PC, so the build does not catch this there.
- A package name is tied to its DJI app key: do not change it. Each app needs its own key.
- Keep DJI keys out of git. They go in `local.properties`, which is already ignored, as `DJI_API_KEY`.
- Git: Claude creates the branches, commits, merges and pushes, with the git user already set in this folder.
  Work on a feature branch. Ask the user to install the app and test it; merge into `main` only after their OK.
- No Claude attribution in commit messages or pull requests (no `Co-Authored-By`, no "Generated with").
  Credit goes in the Credits section below instead.

## Build and test
`java` is not on the PATH, so use the one inside Android Studio. In PowerShell:

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat --parallel :macro-core:test :app-standalone:testDebugUnitTest :app-standalone:assembleDebug
```

`local.properties` can also set `START_LATITUDE` and `START_LONGITUDE`: where demo mode and DJI's simulator start.
Without them it is Neuquén capital.

DJI asks for Java 17, but the app builds with Android Studio's Java 21, SDK included.

The app is arm64 only, so it does not run on a PC emulator: test on the controller.

In Android Studio, keep "Always install with package manager" ticked in Run > Edit Configurations > app-standalone,
and do not use Apply Changes. On Android 11 and later (RC Plus 2), Studio otherwise patches the installed app instead of
replacing it, which breaks DJI's unpacking: the app dies on start in `libSdkyclx_clx.so`. A normal install fixes it.

To update DJI's SDK, change `djiMsdk` in `gradle/libs.versions.toml`. `enableJetifier`, which DJI's guide sets,
is not needed: no dependency uses the old support libraries. The UI kit's newer Google libraries are there for that.

## Hardware
- M300 RTK with Smart Controller Enterprise: standalone app only, DJI's plugin does not support the M300.
- Matrice 4TD: plugin needs MSDK 5.21 and Pilot 19.3. Its controller is the RC Plus 2.
  MSDK 5.17 also supports this drone, so the standalone app is the fallback.

## DJI facts that shape the design
- Stay on MSDK 5.17 for the M300: live streaming breaks on this controller in 5.18, and DJI recommends 5.17.
  https://github.com/dji-sdk/Mobile-SDK-Android-V5/issues/789
- M300 firmware never reports who has flight control or why it changed. The app must stop a macro itself
  on the pause button or stick movement. https://github.com/dji-sdk/Mobile-SDK-Android-V5/issues/735
- On the M300, stick control ends a waypoint mission and it cannot be resumed. So the first version uses
  stick control for everything, KML included. https://github.com/dji-sdk/Mobile-SDK-Android-V5/issues/663
- Obstacle avoidance during stick control needs velocity mode on every axis. DJI lists it for the M300, not
  for the Matrice 4 series. Never rely on it to see wires.
  https://developer.dji.com/api-reference-v5/android-api/Components/IVirtualStickManager/IVirtualStickManager.html
- DJI's simulator runs inside a real drone. Without one, use demo mode. DJI already reports a connected product with
  only the controller on, so check `DjiConnection.status.droneConnected` instead.
- The Smart Controller Enterprise (PM430) sends 192.168.41.x, 50.x, 100.x, 101.x and 120.x to its own internal link
  (`usb0`), ahead of Wi-Fi. On a Wi-Fi network that uses one of those, the router and the computers cannot be reached:
  no DNS, so no internet, no DJI registration (and so no sticks in demo mode), no map and no web page. Seen on
  2026-12-21 with a network on 192.168.100.x. Use another network, such as Windows' mobile hotspot (192.168.137.x).
- DJI recommends sending stick commands at 5 to 25 Hz. Its roll/pitch naming in velocity mode is confusing:
  check the table in
  https://developer.dji.com/doc/mobile-sdk-tutorial/en/Mobile-SDK/basic-introduction/basic-concepts/flight-controller.html

## Status
Done: start-up and registration (checked on the RC Plus 2), DJI's UI kit, the flight screen (video, FPV, map, camera
buttons), the L/R buttons, hidden settings, demo mode, the laser, the macros manager, lines from KML and KMZ files,
inspections with their progress, a web page to manage both, two macros in demo mode (cross and turn 180, and follow a
line), the switcher for types of flight, the wall for measuring gas, and the odometer, both also in demo mode only.
The user tried all three on the RC Plus 2 in demo mode, and wants the wall left as a beta for now. Not flown or tried
with a real drone yet, the
laser, the photos and the two cameras included. Macros on a real drone in DJI's simulator are written, not tried yet.

Next: try the macros in DJI's simulator on the M300, propellers off. Check there:
- The axes, with a slow move: forward must go forward and right to the right. DJI's page contradicts itself about roll
  and pitch, and does not say which way a positive yaw turns. `StickAxes` takes positive yaw as clockwise.
- That a stick, the pause button and turning the simulator off give control back at once.
- That both ways of telling the simulator runs agree. If one stays off, macros refuse to start.
- That the simulated world matches the simulator: where the drone is, which way the nose and the camera point, and
  the height. Power lines shows every line uploaded, where it really is: the towers within 1 km of the drone. Wires without heights in the file hang at 15 m, and with them, at 15 m at the corner closest to that place.

Later: what the thermal lens sees, as a frame over the wide video. Let the pilot choose the angles of the pitch buttons.
The Matrice 4TD zooms in other steps: check what it announces, because `CameraZoom` falls back to those of the H20T.

### Plan: flight types
Power lines, the wall (a beta) and the odometer work in demo mode, and the user tried them. Each one has its own demo scene.

For all of them:
- Keep one `FlightActivity`. Video, map, camera buttons, zoom and laser are shared. A type only adds its macros, what it
  draws on the map, its panel and its demo scene.
- Do not count on the app reopening by itself after a crash: Android often blocks that.
- A macro never resumes by itself after a crash: the app offers to continue, and the pilot presses.

Wall, for measuring gas across a "wall" of air. Only the sensor matters there, not the camera. How it works now:
- The wall has at least two points that are on. They are one path, always named A, B, C and so on without gaps. A new
  point goes at the end, unless the path is clearly shorter with it somewhere else: next to A it becomes A if it is
  outside the path, and B if it is inside. The others then get new letters, also when one is removed or passes another.
- Going up always starts at the first point that is on. Going down (a negative rise) starts at the height of the
  drone, at the closest end, and ends with a pass at the heights of the points. To come back down in the middle of a
  wall: stop, change the rise, and continue.
- Without a highest setting it goes on up to the drone's own limit, 1 m below it because drones get slow there. If the
  drone does not tell its limit, the macro ends when the drone stops climbing.
- On the way to a point it climbs first, then moves, then descends. It does not avoid obstacles, and says so.
- Continuing goes on from where the drone is if it is within 2 m of the line between the two points. If not, it goes
  back to the last point, so nothing is left without measuring.
- The wind can change while it flies: the drone stops, turns its nose and goes on. The points cannot.
- A point set on the map takes the height of the last point, or else that of the drone, or else 15 m.
- Demo mode has its own wall, so a real drone never flies to its points.

Wall, still to do:
- Photogrammetry of a real wall: how the camera looks at the wall with the nose in the wind (the Matrice 4TD may not
  turn its camera that far), or whether the nose then faces the wall, and how often it takes photos so that they
  overlap.
- Heights are above the take-off point, so saved points are wrong if the drone takes off somewhere else. Before flying
  a real drone, save where it took off with the points, and warn or correct them.
- Ask the user whether a pause at each point would help the sensor, and which speed and rise they use.

Odometer, two separate cameras with different lenses, to film cars from the side and from behind. How it works now:
- It has no macros. The pilot flies, and the app points and records with both cameras.
- One button records with both, or stops whatever records. It puts them in video mode first, and they wait up to 2.5
  seconds for each other. If one does not start within 6 seconds, the other goes on and a red button over its video starts
  only that one. A camera that loses the link and comes back shows what it last reported.
- There is one config, for demo mode and real drones: the pitch, yaw and laser distance of each camera. Until the pilot
  saves another, it is left -45, 0 and 60 m, and right -45, 40 and 90 m. The yaw is from the drone's nose.
- The saved laser distance is only shown next to the one measured now. A laser that measures nothing is saved without one.
- Those defaults do not match on flat ground: from where the left one measures 60 m, the right one also does at 45 and 40,
  and lands 10 m short of the road. At 28 and 58 it measures 90 m and sees it. `DemoRoadTest` has the figures.

Odometer, still to do:
- Ask whether the pilot must fly to the laser distance, and whether the app should then help, or if it is only a check.
- Ask which cameras and lenses they use. The app only knows the zoom, not the lens of each camera.
- The video does not focus or measure light where the pilot taps, because a tap chooses the camera.

About the lines and inspections:
- Only heights with `altitudeMode` absolute count. They are above sea level, so `FollowLine` only compares them with each
  other. Without them the drone stays level, whatever the ground does.
- The app does not know how high the drone is above the wires, so `FollowLine` asks for distance to the side.
- It does not check whether other lines cross the route.
- Demo photos only count in inspections made in demo mode, and real ones in the others. Keep it that way.
- The pilot's files have no towers and only the corners of each line, up to 4 km apart. So what is done is worked out from
  the photos, and a tower without a photo shows as missing only if `Coverage.spanM` is close to the real distance.
- Photos that no inspection can get wait in memory, and a new inspection can start with them.
- The web page has no encryption: the code keeps people out, but whoever controls the network can read what is sent.

Known limits of the flight screen:
- The map needs internet, except for places already seen. It has no satellite images yet.
- DJI's kit has no gallery, waypoint planning, laser rangefinder or thermal palettes, unlike DJI Pilot.

Check with a real drone:
- That every photo counts once in the inspection, also in interval mode.
- That the camera accepts the zoom while the video shows the wide lens: DJI's documentation asks for the zoom lens.
- That `ZoomFrame` matches what the zoom lens sees. It takes a zoom of 1 as the wide picture.
- That the pitch buttons reach +20.
- That the laser turns on by itself and stays on while recording, taking photos and changing lens, and comes back after the
  camera restarts. The camera has two laser modes (`KeyLaserWorkMode`), and the app leaves it in the one it has: check that
  `KeyLaserMeasureEnabled` says it is on in DJI's default, `OPEN_ALWAYS`. If not, no distance shows.
- The odometer, on the M300 with two cameras:
  - That both videos show at once. If one stays black, try `ICameraStreamManager.enableStream`.
  - That both cameras record, how far apart they start, and what the record button of the controller does meanwhile.
  - That both lasers stay on at once.
  - That each camera turns to its pitch and yaw, and that the yaw is from the drone's nose. It may depend on the mode of
    the gimbal (`KeyGimbalMode`). Also how far each can turn to the side.
  - That the dials move the camera the pilot taps (`KeyControllingGimbal`), and the left one again after leaving.
- That `KeyHeightLimit` tells the real height limit, and how a drone slows down near it: `StraightFlight` gives up
  after 6 seconds without getting closer.
- That the drone holds its place with the nose in a strong wind: `StraightFlight` wants it within half a metre at the ends.
- That the video on screen is 4:3 in photo mode. `ZoomFrame` uses the size that the drone reports.

Test before any real flight: what the drone does if the link drops or the app crashes during a macro, and
whether moving the sticks or pressing pause really gives control back on the M300.

Still to ask the user: camera, RTK or not, how close over the wires `CrossLine` may pass (now 5 m), whether the KML
files have real wire heights, and the longest distance between towers (now 200 m for real inspections).

## Credits
Built by nob with help from Claude (Anthropic).
