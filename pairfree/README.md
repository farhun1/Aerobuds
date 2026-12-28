# PairFree's brand protocols

This folder is a part of [PairFree](https://github.com/Omega-Destroyer/PairFree), an open-source app for Bluetooth headsets.
Aerobuds uses it to control the brands it has no code of its own for. It has no screens and no Android code.

Taken from commit `6fda6497b400e0eb6b366e4fbc48b6983a7fa4c1`:

| Here | In PairFree | What it is |
|---|---|---|
| `protocol` | `android/protocol` | the messages, sessions and model tables of each brand |
| `core` | `android/core` | brand drivers, connection, equalizer, names of the settings |
| `data` | `data` | what the model tables are made from when building, and what the tests read |

Comments that name `docs/`, `tools/`, `CLAUDE.md` or a file of `data/` that is not here mean PairFree's repository.

## What was removed

- Apple (and Beats), OnePlus (with OPPO and realme), Nothing (with CMF), HONOR, EDIFIER and Soundcore: Aerobuds has its own code for them.
- Xiaomi, and the realme models behind realme Link's serial protocol: they need a maker's private key or sign-in, which Aerobuds does not work around.
- The hearing tests, also those of Samsung and JBL.
- The tools that record, compare and report what a maker's app sends.
- The GIF and JPEG writers, which only HONOR's cases used.
- PairFree's app, desktop programs, documents and scripts, the data that nothing here reads, and the tests of all of the above.

Names of the removed brands are still known (`Identify.kt`, `data/identify.json`), so that no other brand takes their headsets for its own.

## What was changed

These files differ from PairFree's. Aerobuds changed them on 2026-12-27 and 2026-12-28.

In `core/src/main/kotlin/io/github/omegadestroyer/pairfree/`:

- `brands/BrandDriver.kt`, `brands/Jbl.kt`, `brands/Qcy.kt`, `brands/Samsung.kt`: without the hearing tests and the removed brands
- `brands/BrandDriver.kt`, `brands/SkullcandyQualcomm.kt`, `brands/Tozo.kt`: `idle` tells whether messages are still waiting
- `brands/Huawei.kt`: holds `offsetSeconds`, which was in the removed `Honor.kt`
- `brands/Transport.kt`, `eq/BrandBandEqs.kt`, `eq/VendorBandEqs.kt`: without the removed brands

In `protocol/src/main/kotlin/io/github/omegadestroyer/pairfree/protocol/`:

- `Conversation.kt`: `idle`, as above
- `bose/BoseSession.kt`: a setting the headphones do not have is not asked for again and again
- `huawei/HuaweiTalk.kt`: the sound that finds an earbud can be stopped at once, not only after 3 seconds
- `Identify.kt`: without the services and model names of the removed brands
- `jbl/JblSession.kt`: without the hearing test
- `skullcandy/BesTota.kt`: uses the CRC-32 of `PixelHdlc`
- `skullcandy/Sha256.kt`: moved here from the removed `soundcore` folder

Build files and data:

- `core/build.gradle.kts`, `protocol/build.gradle.kts`, `protocol/tables.gradle.kts`: paths, Java 11, without the removed brands
- `data/unused_ids.json`: without the removed brands, four entries added
- `data/moondrop/research/verification.json`, `data/soundpeats/reports/S5_0.4.9.txt`: only what the tests read

Tests:

- `BrandMatchTest`, `ConversationTest`, `EqTuningTest`, `GapAuditTest`, `IdentifyTest`, `RequestsTest`, `JblLive775Test`, `JblPersonifiRunTest`: without the removed parts
- `QcyTest`: example Bluetooth addresses
- `RowWordTypesTest`, `SamsungBuds3ProHomeTest`: paths. `core/src/test/resources/rows/formats.xml` is new, cut from PairFree's `strings.xml`
- `RowBehavioursTest` and `core/src/test/resources/rows/rows_golden.tsv`: without the settings of the removed brands (only lines taken out)

Line endings were made the same everywhere (`Bose.kt`, `Cambridge.kt`, `Fairbuds.kt`, `Pixel.kt`, `Skullcandy.kt` had mixed ones).

## Tests

```
./gradlew :pairfree:protocol:test :pairfree:core:test
```

## How to update

1. In a clone of PairFree, look at what changed since the commit above:
   `git diff 6fda6497 HEAD -- android/protocol android/core data`.
2. Copy the changed files of the brands kept here. For the files listed above, make the change by hand.
3. Do not take back anything from the list of removed things.
4. Run the tests, look for private data (real Bluetooth addresses, serial numbers) in new test data, and write the new commit, date and
   changed files into this file.

## Licence

PairFree is under the GNU General Public License, version 3 or any later version ([LICENSE](LICENSE)).
`protocol/src/main/kotlin/io/github/omegadestroyer/pairfree/protocol/samsung` is made from GalaxyBudsClient and is under version 3 only.
An app built with this folder is therefore shared under version 3.

PairFree credits these projects for the brands that are here:

- Samsung: [GalaxyBudsClient](https://github.com/timschneeb/GalaxyBudsClient) by Tim Schneeberger (GPL-3.0-only), whose protocol, model list and state layouts the code is ported from.
- Huawei: [LibreBuds](https://github.com/librebuds/librebuds) and [HuaweiPods](https://github.com/Nshpiter/HuaweiPods) (both GPL-3.0-or-later), and [OpenFreebuds](https://github.com/melianmiko/OpenFreebuds) by MelianMiko (GPL-3.0, facts only).
- Pixel Buds: [pbpctrl](https://github.com/qzed/pbpctrl) by Maximilian Luz (MIT or Apache-2.0), whose framing the code follows, and [OpenControl for Pixel Buds Pro 2](https://github.com/tedsluis/opencontrolpixelbudspro2) by tedsluis (AGPL-3.0, facts only).
- Bose: [bosectl](https://github.com/aaronsb/bosectl) by aaronsb (MIT).
- JBL: [JblTray](https://github.com/emperorbug46/JblTray) by emperorbug46 (MIT) and [JBL-Headphones-App](https://github.com/FajkPes/JBL-Headphones-App) by FajkPes (no licence, facts only).
- QCY: [OpenQCY-Desktop](https://github.com/GiorgioRafael/OpenQCY-Desktop) by GiorgioRafael (MIT) and [Quicky](https://github.com/hui1601/Quicky) by hui1601 (no licence, facts only).
- Sony: [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge) (AGPL-3.0, facts only).
- Denon: [OpenNura](https://github.com/jamesy0ung/opennura) by jamesy0ung (GPL-3.0, a cross-check only).

"Facts only" means that none of that project's code is here. The MIT licence text is in
[licenses/PairFree-parts-MIT.txt](../licenses/PairFree-parts-MIT.txt).

The people who sent PairFree reports, recordings and code are named in its
[CONTRIBUTORS.md](https://github.com/Omega-Destroyer/PairFree/blob/main/CONTRIBUTORS.md).
