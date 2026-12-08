# Forma Studio

Native Android reference camera for anatomically faithful AI portraits. All vision processing is on-device; no Internet permission. Initial implementation uses bundled ML Kit face and pose models with CameraX and Compose.

## First version
- Front camera, image picker reference, mirror toggle, head yaw/pitch/roll and shoulder orientation estimates. Dynamic live/target axes and optional approximate composition matching after 3:4 reference cropping.
- Presets for front and three-quarter identity captures; full profile tracking is experimental and does not auto-capture without reliable face detection.
- Natural Turkish spoken corrections (very slightly, gently, a little more, further) based on internally measured remaining angles, relative distance and framing error; numeric angles are shown only in the diagnostics; live voice independent of AUTO; repeated unresolved instructions. Default unmirrored camera preview matches unmirrored saved photo; camera mirror is display-only, intentional reverse pose is separate. The reference thumbnail and geometry use the same preview transform.
- face exposure and edge-detail heuristics, 1.5-second stable auto shutter, unfiltered JPEG saved to Pictures/Forma Studio.
- R8 optimized release; no beauty filter or synthetic lighting.

Estimates are not calibrated 3D anatomy, actual lux, physical camera distance or gaze. The light and detail thresholds need device calibration. Full profile, rear-camera guidance, LUTs, automated reference packs and persistent reference library are not yet implemented.

## Build
JDK 17, Android SDK 35, Gradle 8.9. `gradle testDebugUnitTest assembleRelease`. CI always produces a signed, R8-optimized installable APK. When no permanent signing secrets or certificate variable exist, CI generates a random temporary key for that run, verifies the APK certificate, and removes the key. Temporary builds are for testing; updating across different keys requires uninstalling the prior app (which can remove app data). Download the Forma-Studio-installable artifact and extract its APK. For a stable update signature configure repository secrets once using `scripts/setup-signing.sh` on a trusted machine with gh and keytool. Preserve the keystore and password; never commit them. The setup script pins the public certificate fingerprint and dispatches a signed build; it refuses to replace an existing identity. CI verifies the actual APK certificate. If signing configuration is partially present, CI fails rather than silently changing the identity. Set VERSION_CODE to a monotonically increasing integer for releases (CI uses run number). Do not distribute a debug APK as the permanent install.
