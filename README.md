<p align="center"><img src="logo/aerobuds.png" width="112" alt="Aerobuds logo"></p>
<h1 align="center">Aerobuds</h1>
<p align="center">Control your earbuds, neckband or headphones from one small Android app.<br>No account, no internet permission, no tracking.</p>

<p align="center">
  <img src="docs/images/list.png" width="200" alt="List of paired headsets">
  <img src="docs/images/noise.png" width="200" alt="Battery and noise control">
  <img src="docs/images/eq.png" width="200" alt="Equalizer">
  <img src="docs/images/controls.png" width="200" alt="Button settings">
</p>
<p align="center"><sub>Pictures taken with simulated headsets.</sub></p>

## Why

Most headsets need their maker's app, and most of those apps want an account, an internet connection and a long list of
permissions. Aerobuds talks to the headset over Bluetooth and to nothing else.

## Features

- **Battery** of each earbud and the case
- **Noise control:** cancelling with its strengths, transparency, off
- **Equalizer:** the headset's presets and custom equalizer
- **Buttons and gestures:** what each press or tap does
- **More, if the headset has it:** game mode, spatial audio, LDAC, wear detection, ear-fit test, two devices, find my headset
- **Find my phone:** press a realme headset's button four times and the phone rings, even on silent
- **Phone equalizer** for headsets without their own: presets and 10 bands (Android 9 and newer)

A setting appears only if your headset reports it. After every change the app asks the headset again and shows its answer.

## Supported headsets

| Headset | Support | Tested on a real one |
| --- | --- | --- |
| realme, DIZO | Full control | Yes: Buds Wireless 5 ANC |
| HONOR | Noise control and settings, depending on the model | Yes: CHOICE AM61 Pro |
| Xiaomi, Redmi | Battery and ringing ([why not more](docs/devices.md#xiaomi-and-redmi)) | Yes: Redmi Buds 6 Active |
| Nothing, CMF (21 models) | Full control | Not yet |
| OnePlus (27 models) | Full control; some may refuse changes | Not yet |
| soundcore by Anker (44 models) | Full control | Not yet |
| Edifier (some models) | Noise control and settings | Not yet |
| AirPods, some Beats | Noise control and settings; needs a phone without Android's [Bluetooth fault](docs/devices.md#airpods) | Not yet |
| oraimo FreePods 4 | Noise control and equalizer | Not yet |
| Any brand with Google Fast Pair | Battery and ringing, if the headset offers them | |
| Everything else | Battery that Android reports, and the phone equalizer | |

"Not yet" means tested only with recorded messages and simulated headsets. Model lists and limits are in
[docs/devices.md](docs/devices.md).

**Do you own one of these?** Please [open an issue](https://github.com/farhun1/aerobuds/issues) and say what works and what
does not.

## Install

1. Download the `.apk` from the [latest release](https://github.com/farhun1/aerobuds/releases/latest) and open it. You need
   Android 8.0 or newer.
2. Pair the headset in Android's Bluetooth settings.
3. Open Aerobuds, allow "Nearby devices" (Android 12 and newer) and pick your headset.

If it cannot connect, force-stop the maker's app. Only one app at a time can control a headset.

## Privacy

Aerobuds sends nothing to any server, and it cannot: it has no internet permission.

| Permission | Used for |
| --- | --- |
| `BLUETOOTH_CONNECT` ("Nearby devices"), `BLUETOOTH` on Android 11 and older | Talking to paired headsets |
| `MODIFY_AUDIO_SETTINGS` | The phone equalizer, and a loud "find my phone" |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Keeping those two running with the app closed |
| `POST_NOTIFICATIONS` | Their notifications; you can refuse |

- The build fails if any other permission gets in, also through a library.
- Only the phone equalizer's settings and the "find my phone" switch are saved, inside the app. They are not backed up.
- Addresses are masked in the app's diagnostics, which are gone when the app closes.

Android's list also shows `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. AndroidX adds it to keep other apps out; it grants
nothing. This covers Aerobuds only, not Android's own Bluetooth or the headset's firmware.

## What it does not do

- **Settings behind a maker's own lock,** such as gestures on Xiaomi and Redmi earbuds. Aerobuds does not break or imitate locks.
- **Firmware updates.** They need the maker's servers.
- **Add Dolby Atmos or OReality Audio.** Those belong to the phone. Aerobuds shows whether it has them and opens their page.

## Build it yourself

With JDK 21 and the Android SDK (platform 37.2):

```sh
./gradlew :headsets:test testDebugUnitTest assembleDebug
```

[docs/development.md](docs/development.md) explains how the code is organised, how to add a brand or a model, and how
releases are made.

## Credits

Several brands were understood only thanks to the work of others:

- OnePlus: [oneplus-buds-omarchy](https://github.com/GazzasaurusRex/oneplus-buds-omarchy), [EncoDeck](https://github.com/TIANLI0/EncoDeck)
- AirPods: [LibrePods](https://github.com/kavishdevar/librepods), [CAPod](https://github.com/d4rken-org/capod)
- soundcore: [OpenSCQ30](https://github.com/Oppzippy/OpenSCQ30), also the source of the recorded messages in the tests
- HONOR: [OpenFreebuds](https://github.com/melianmiko/OpenFreebuds)
- oraimo: [omarchy-oraimo-freepods](https://github.com/karem505/omarchy-oraimo-freepods)
- Nothing, CMF: [ear-web](https://github.com/radiance-project/ear-web), [ear-desktop](https://github.com/DiegoLikesPizza/ear-desktop),
  [EarA](https://github.com/oneydef/EarA), [BudsLink](https://github.com/maniacx/BudsLink),
  [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge)
- Edifier: [mEDIFIER](https://github.com/wh201906/mEDIFIER), [HyperEars](https://github.com/silverpoetry/HyperEars), BudsLink, EncoDeck

The app uses [AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass)
([Apache 2.0](licenses/HiddenApiBypass-Apache-2.0.txt)) for AirPods only, and the fonts
[Doto](licenses/Doto-OFL.txt) and [Space Grotesk](licenses/SpaceGrotesk-OFL.txt) (SIL Open Font License 1.1), cut down to
what it needs.

## Licence

[GNU General Public License 3.0](LICENSE).

Aerobuds is not made by or connected to Apple, Anker, Edifier, HONOR, Nothing, OnePlus, oraimo, realme, Xiaomi or any other
maker of headsets. Their names are used only to say what the app works with.
