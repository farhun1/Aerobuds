# Development

Model lists and what is known about each brand are in [devices.md](devices.md).

## How the code is organised

Two modules of our own, and `pairfree` with the brands taken from the PairFree project ([what it is](../pairfree/README.md)).
`headsets` is plain Kotlin that knows how each brand talks; it has no Android in it, so all of it can be
tested on a computer. `app` is the Android part: screens, Bluetooth sockets, the phone equalizer and find my phone.

```
headsets/src/main/kotlin/app/aerobuds/
  headset/    what all brands share
    Snapshot.kt       what a headset shows and offers: batteries, switches, choices, sliders
    Headset.kt        a connected headset: start, refresh, set, ring
    StreamHeadset.kt  the reading thread, and asking a question and waiting for its answer
    Support.kt        the list of brands, and which one a device belongs to
  apple/      AirPods
  fastpair/   Google Fast Pair, for any brand
  honor/      HONOR
  oraimo/     oraimo
  nothing/    Nothing and CMF; start with Nothing.kt
  edifier/    Edifier
  soundcore/  soundcore by Anker; start with Soundcore.kt
  shared/     all brands from pairfree/: SharedBrands.kt recognises them, SharedPage.kt draws them, Allowed.kt says what is
              never offered
  realme/     realme, DIZO, OnePlus, OPPO; it came first and has its own, larger page in the app

app/src/main/java/app/aerobuds/
  HeadsetViewModel.kt  connects, tries each way in turn, and passes changes on
  bt/                  paired devices, sockets, Bluetooth for the shared brands (shared/), what the phone's own sound can do
  audio/               the phone equalizer
  find/                find my phone
  ui/                  the screens; BrandScreen.kt draws the page of every brand but realme
```

A brand turns what its headset reports into a `Snapshot`, and one screen draws it. A change goes back as the id of the
setting and its new value; then the brand asks the headset again and shows what it answers.

**To add a brand:** make a package with an `object` that implements `Brand` (how to recognise it and where to connect) and
a class that extends `StreamHeadset`, and add the object to `BRANDS` in `headset/Support.kt`. No screen has to change.
`oraimo/Oraimo.kt` is the shortest complete example.

**To add a OnePlus model:** add a line to `realme/OnePlus.kt` with its presets and the way it numbers its noise modes.

**To add a soundcore model:** write down in `soundcore/Models.kt` in which order it reports its settings. Every setting the
app already knows then works.

**To add a Nothing, CMF or Edifier model:** add an entry to `nothing/Models.kt` or `edifier/Models.kt`.

## Build

You need JDK 21 and the Android SDK (platform 37.2). Point `sdk.dir` in `local.properties`, or `ANDROID_HOME`, at the SDK.

```sh
./gradlew :headsets:test :pairfree:protocol:test :pairfree:core:test testDebugUnitTest lintDebug assembleDebug
```

`assembleRelease` makes the small, shrunk APK. It needs about a third less memory than the debug build. Without a signing
key it stays unsigned; to sign it, set `AEROBUDS_KEYSTORE` (path of the `.jks` file, key alias `aerobuds`) and
`AEROBUDS_KEYSTORE_PASSWORD`.

The build fails if the app asks for a permission that is not on the list in `app/build.gradle.kts`.

## Release

A release is made only when someone starts it: **Actions > Release > Run workflow**. Pushing code releases nothing.

The workflow tests and builds the version in the `VERSION` file, publishes it as a GitHub release with the APK, and then
writes the next version into `VERSION`. Versions go 0.1, 0.2 ... 0.10, 1.0, 1.1 ... 1.10, 2.0 and so on
(`.github/next-version.sh`). To jump to another version, edit `VERSION` before you start the workflow, but never go back:
Android refuses to install an older version over a newer one.

It needs two repository secrets (**Settings > Secrets and variables > Actions**):

| Secret | Value |
| --- | --- |
| `AEROBUDS_KEYSTORE_BASE64` | The `.jks` file as base64 text |
| `AEROBUDS_KEYSTORE_PASSWORD` | Its password |

Keep a copy of the key somewhere safe. Android installs an update only if it is signed with the same key.

## How things work

### Find my phone

A realme-type headset can make the phone ring: press the neckband's play/pause button, or tap an earbud, four times.
The switch appears only if the headset reports the feature, and it is off until you turn it on.

- Aerobuds then stays connected to the headset in the background, in a foreground service with a notification.
  Meanwhile the maker's app can't control that headset. With the switch off, the link is held only on screen.
- The phone rings from its own speaker at full alarm volume, also when it is on silent. It stops when the headset
  says so, when you stop it on the phone, or after a minute, and then the alarm volume goes back to what it was.
- After a phone restart, open Aerobuds once to start it again.
- Some phones (HyperOS, for one) stop the app completely when it is swiped away from recent apps. Open it again to turn
  this back on.
- The headset stays silent about the presses unless the app opens the link as realme Link does: capabilities, packet
  size, colour, then a subscription to every event the headset lists (`Tl.greet`, `Tl.subscribe`). Which of these steps
  the headset insists on was not tested.

### Audio effects

The equalizer runs on the phone and changes the sound before it is sent, so nothing is stored in the headset and
it does not follow the headset to another device.

- It is active only while a Bluetooth audio device is connected. The phone's own speaker is not changed.
- It runs in a foreground service with a notification, and only while you have it switched on. After a phone
  restart it starts again when you open Aerobuds.
- Boosting a band lowers all the others instead, so nothing clips or gets louder.
- It adds about 40 ms of delay, and a narrow change in the deepest bass is softer than the slider shows.
- It cannot reach sound that the phone sends through its own spatial audio (Immersive sound on Xiaomi phones).
  Aerobuds says so when that is on; use one or the other.
- It works on top of the phone maker's own effects, such as Dolby.
