# Polyform 3D Studio (Android)

A mobile-first 3D creation app: model, edit meshes, sculpt, add materials and lights, animate, render images and export to GLB / OBJ / STL. Everything runs on the phone with no internet needed (internet is only used for ads).

Built from the "Android Blender Studio" blueprint, Phase 1 to 6, plus the first stage of Phase 7 (offline AI command assistant).

## What works today

| Area | Features |
| --- | --- |
| Home | Project gallery with thumbnails, 7 starter templates, rename / duplicate / delete |
| Viewport | One-finger orbit, two-finger pan and pinch zoom, tap to select, double-tap to focus, view presets, grid with axes |
| Objects | Cube, sphere, ico sphere, cylinder, cone, torus, plane, capsule, pyramid; 15 ready-made models (sports bike, car, house, tree, robot, rocket, character base and more) |
| Transform | Move / rotate / scale by dragging, axis lock (X/Y/Z), snapping, exact number entry, groups and parenting, duplicate, hide, delete |
| Edit mode | Vertex and face selection, move / rotate / scale selection, extrude faces, delete, subdivide, smooth |
| Sculpt | Draw, clay, smooth, grab, pinch, inflate, flatten, crease; radius, strength, invert, X mirror symmetry |
| Materials | Base colour, metallic, roughness, emission, image textures from the gallery, texture tiling, 8 presets |
| UV | Box, planar, cylindrical and spherical UV projection |
| Lighting | Sun (direction, height, strength, colour), sky colours, ambient, exposure, up to 4 point / spot lights, 5 lighting presets |
| Camera | Scene cameras with field of view, look-through, align to view |
| Animation | Keyframes on a timeline, auto-key, playback, ease in/out, quick animations (spin, bounce, float, pulse, wobble), exported to GLB |
| Render | PBR viewport renderer, final renders up to 4K with 2x supersampling, transparent background, save to gallery or share |
| Files | Import GLB, OBJ, STL; export GLB (materials, textures, hierarchy, animation), OBJ, STL; autosave every 45 s and when the app is backgrounded |
| AI assistant | Offline natural-language commands ("create a red sports bike", "add 3 gold spheres", "make it spin", "sunset lighting"), with voice input |
| Ads | AdMob banner on the home screen and an interstitial after export/render (at most every 3 min), with Google's consent form (UMP) |

### Not in this version (next phases)
- Rigging, bones and weight painting (blueprint Phase 5 second half).
- Real-time shadows and depth of field.
- Generative AI models (text-to-3D / image-to-3D through ONNX Runtime). The assistant today maps language to safe editor commands without a model download, as the blueprint's "AI command interpreter" describes.
- Godot was not embedded: a custom OpenGL ES 3 renderer builds in CI with no extra toolchain, starts instantly and keeps the APK small. See "Architecture".

## AI Cartoon Studio

Type a story on the home screen (or in the editor's AI tab) and the app makes a cartoon video, fully offline:

1. **Plan:** the offline interpreter reads the prompt and writes a scene plan in the [scene JSON contract](docs/scene_schema.md): cast, props, background, shots, camera presets and dialogue.
2. **Validate:** `CartoonValidator` only lets through installed characters, objects, actions and sane frame ranges.
3. **Animate:** `CartoonCompiler` builds the original cartoon characters and bakes walking, gestures, expressions, blinking, lip sync and camera cuts.
4. **Voices:** each line is spoken with the phone's offline text-to-speech (pitch and speed per character), lip sync is re-timed to the real audio.
5. **Export:** 1280×720, 25 fps H.264 + AAC MP4 in Movies/Polyform.

Then keep chatting to edit: "make the boy walk to the farmer", "close up on the boy", "make the farmer happy", "add a football", "the girl says 'Hello!'", "make it night", "change the background to the beach", "make it 40 seconds", "make the video". Every edit is one undo step.

Built-in library: 9 characters, 10 objects, 5 backgrounds (see `ai/cartoon/CartoonLibrary.kt`).

### Godot 4 stage

The Cartoon Studio screen renders with an embedded **Godot 4.8** engine (`org.godotengine:godot` from Maven Central, compatibility renderer):

- `godot/` is the Godot project. It ships inside the APK as assets, so CI needs no Godot export step.
- The app compiles the cartoon and writes a render JSON (`studio/GodotSceneWriter.kt`); `godot/scripts/scene_director.gd` builds the characters, props, lights and sky from it, with real-time shadows.
- `timeline_manager.gd` plays and scrubs the timeline, `camera_manager.gd` switches between the story camera and a free orbit view (drag to orbit, pinch to zoom), `video_recorder.gd` renders every frame at 1280×720 for the MP4.
- `ai_command_receiver.gd` talks to the app through the `PolyformStudio` plugin (`studio/StudioBridge.kt`): the app sends JSON commands, Godot sends back the frame, play state and recorded pixels.
- The studio runs in its own process (`:studio`) because Godot can start once per process.

Preview the stage on a desktop with Godot 4.8: `godot --path godot -- --scene=/path/scene.json` (add `--record=/out/dir` to save frames). Running the unit tests with `STAGE_JSON_OUT=/tmp/stage.json` writes a sample scene. CI does the same and uploads the frames as the `godot-stage-preview` artifact.

## Build with GitHub Actions

Every push to `main`, every pull request and every `v*` tag runs `.github/workflows/android.yml`. It runs the unit tests and builds:

- `PolyformStudio-<version>-debug.apk` (install directly to test; always uses test ads)
- `PolyformStudio-<version>-release.apk` (signed if the keystore secrets are set)
- `PolyformStudio-<version>-release.aab` (upload this to Google Play)

Download them from the run's **Artifacts** section. Pushing a tag such as `v1.0.0` also creates a GitHub Release with the files attached.

### Secrets to add

Repository **Settings → Secrets and variables → Actions → New repository secret**:

| Secret | What it is |
| --- | --- |
| `ADMOB_APP_ID` | AdMob app ID, looks like `ca-app-pub-1234567890123456~1234567890` |
| `ADMOB_BANNER_ID` | Banner ad unit ID, `ca-app-pub-…/…` |
| `ADMOB_INTERSTITIAL_ID` | Interstitial ad unit ID, `ca-app-pub-…/…` |
| `KEYSTORE_BASE64` | Your upload keystore, base64 encoded (see below) |
| `KEYSTORE_PASSWORD` | Keystore password |
| `KEY_ALIAS` | Key alias inside the keystore |
| `KEY_PASSWORD` | Key password |

Optional **variables** (same page, Variables tab): `APPLICATION_ID` (defaults to `com.polyform.studio`; it can't change after you publish) and `PRIVACY_POLICY_URL` (shown in Settings; Google Play needs one because of ads).

Without the AdMob secrets the app uses Google's test ad IDs. Without the keystore the release files are unsigned.

### Create the upload keystore (once)

```bash
keytool -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 upload.jks > upload.jks.b64      # macOS: base64 -i upload.jks -o upload.jks.b64
```

Paste the contents of `upload.jks.b64` into `KEYSTORE_BASE64`. Keep `upload.jks` and its passwords somewhere safe; never commit them.

## Build locally

Needs JDK 17 and the Android SDK (API 35).

```bash
./gradlew testDebugUnitTest assembleDebug
```

Local values can go in `local.properties` (git-ignored) using the same names as the secrets.

## Architecture

```
app/src/main/java/com/polyform/studio/
├── core/math        Vec3, Mat4 (pure Kotlin, unit-testable)
├── core/mesh        Mesh, primitives, weld/subdivide/smooth/raycast/UV ops, binary mesh files
├── core/scene       Scene model (objects, materials, lights, cameras, keyframes), animation evaluation
├── core/project     Project storage: projects/<id>/project.json + meshes/*.mesh + textures/ + thumb.png
├── render           OpenGL ES 3 PBR renderer, orbit camera, touch handling, off-screen capture
├── editor           EditorViewModel (tools, undo/redo, edit mode, sculpt), templates, sculpt brushes
├── ai               Offline command interpreter; ai/cartoon: scene JSON planner, validator, compiler, chat edits
├── studio           Cartoon Studio screen hosting the Godot 4 stage, its bridge plugin and render JSON writer
├── io               GLB / OBJ / STL import and export
├── ads              AdMob + UMP consent
└── ui               Jetpack Compose screens: home, editor and panels, settings
```

Rendering is on demand: the viewport only draws when something changes, which saves battery and keeps the phone cool.

## Licenses
App code: add the license of your choice. Dependencies: AndroidX/Compose and Kotlin libraries (Apache 2.0), Google Mobile Ads SDK and UMP (Google terms).
