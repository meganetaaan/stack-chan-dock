# Android Dock: direct Gemma audio pilot

Compare Vosk → Gemma text to a single WAV sent to Gemma after PTT release.
Both routes keep the existing TTS and sink. This pilot does not implement incremental
Gemma audio input, direct user captions, or multi-turn direct audio history.

Supply the pinned native artifacts in [app/libs/README.md](../app/libs/README.md).
An unprovisioned checkout does not build. Do not replace missing AARs with stubs.

```sh
./scripts/dev.sh ./gradlew -PvoiceDiagnostics=true :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
```

The build uses the standard app ID and debug signing. Do not uninstall an existing
app to work around signature mismatch.

## PTT over the normal app or USB route

With the pilot APK installed, create `files/ptt-gemma-audio-enabled` under the app
sandbox using `adb shell run-as jp.stackchan.localvoicepoc`, then restart the app.
The armed build initializes Gemma's audio backend for both routes, disables capture,
and uses a fresh conversation for either mode. Automatic mode remains unchanged.

Create `files/ptt-gemma-audio` to enable direct audio for the next press. Remove
it to return to incremental recognition. Remove the arming file and restart to
leave comparison mode. `adb logcat -d -s DockPTT:I` records the timed stages.

## Matched inputs without a microphone

The explicit instrumentation test requires installed Gemma 4 E2B, Japanese Vosk
and Piper assets. It downloads nothing. Stage only approved synthetic mono
PCM16 16 kHz WAVs with canonical headers in the app's `files/ptt-gemma-fixtures/`.
Use the matching signed instrumentation APK.

```sh
adb shell am instrument -w -e class jp.stackchan.localvoicepoc.conversation.DirectAudioDevicePilotTest -e directAudioPilot true jp.stackchan.localvoicepoc.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -s DockGemmaPilot:I
```

The harness replays identical 20 ms PCM chunks at the same pace and reverses
route order on alternating fixtures. It records the reply for scoring, first model
text, first TTS PCM, and first PCM queued after release. Queued PCM is not
acoustic onset. This harness uses Android AudioTrack, not the Stack-chan USB
speaker. Measure actual sound with the regular UI/USB route and independent timing.
