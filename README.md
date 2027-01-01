# Goal Gardens 🌻

Fill a bottle through the day, pour it on a plant when it's full, and watch the plant bloom when the week's goal is reached. Each month grows a new floating plot.

## Run it

Everything comes from Nix (flakes on). Nothing needs installing by hand.

```bash
nix run .#emulator   # start an Android emulator (first run downloads its image)
nix run .#install    # build, install and open on the running emulator or a plugged-in phone
nix run .#test       # rule tests and screen tests; pictures land in app/build/shots
nix develop          # a shell with gradle, adb and the SDK
```

The emulator needs `/dev/kvm` to be usable. If it's missing, turn on virtualisation in the BIOS (SVM on AMD, VT-x on Intel). Without it the emulator still boots, but very slowly.

A small, signed-with-the-debug-key APK for a phone: `nix develop -c gradle :app:assembleRelease`, then `app/build/outputs/apk/release/app-release.apk`.

## How goals grow

| Goal | Through the day | Through the week | Done |
| --- | --- | --- | --- |
| Fill up (amounts) | fills a vessel, which pours when the day goal is hit | the plant gets taller, with a leaf (or arm, spot, lily pad) per full day | blooms when the week's **total** is reached |
| To-do list | seeds flower as they're ticked | each finished day flowers on an arch | a lantern lights |
| Once a day | hold to water | one petal per day | the flower opens |
| Once a week | hold to feed | | a fruit on the month's tree |

- The week goal is about the total, not the number of full days. An unfinished day's amount soaks in overnight.
- A week belongs to the month that holds most of its days.
- Changing a target never changes plants from earlier weeks.
- Tap a day in the week strip to fill in one you missed. For older weeks, zoom out, tap the plant, then Visit.

## Where things are

`app/src/main/java/garden/goalgardens/`

- `Model.kt`, `Growth.kt`: stored data, and the rules that turn the log into plants (no Android in here)
- `Store.kt`: one JSON file, backups, the sample garden
- `Plants.kt`, `Vessels.kt`, `Palette.kt`: all the drawing. New biomes and month variations go here
- `GardenView.kt`: plots, camera and gestures
- `App.kt`: the main screen and what happens when you log something
- `Fx.kt`, `Feel.kt`: particles, sound and vibration

Debug builds can pretend it's another day, and add a sample garden:

```bash
adb shell am start -S -n garden.goalgardens/.MainActivity --es today 2027-02-01 --es sample Desert
```

The flake sets `android_sdk.accept_license = true`, which accepts the Android SDK licence.

## License

[CC0 1.0](LICENSE): this project is dedicated to the public domain. The Nunito font (`app/src/main/res/font/nunito.ttf`) is third-party and stays under the [SIL Open Font License 1.1](licenses/Nunito-OFL.txt).
