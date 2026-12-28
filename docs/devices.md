# Supported headsets in detail

Aerobuds picks a connection method from what the headset advertises, not
only from its name. If one method gets no answer, it tries the next.

Tested on hardware:

- **realme Buds Wireless 5 ANC** (realme method). Every control works except connecting, disconnecting and
  forgetting remembered devices, which have not been exercised.
- **Redmi Buds 6 Active** (Fast Pair). Battery for each earbud, ringing and the phone equalizer work.
- **HONOR CHOICE AM61 Pro** (HONOR method). Battery and firmware are shown, and it reports back every noise mode it is set to.

Other models are untested. For AirPods and soundcore headsets the decoding is tested with packets that other projects
recorded from real ones, for HONOR, oraimo, Nothing, CMF and Edifier with the few examples there are, and the screens with simulated headsets.

## Brands from PairFree

Aerobuds uses the brand code of the [PairFree](https://github.com/Omega-Destroyer/PairFree) project for these:

1MORE, Baseus, beyerdynamic, boAt, Bose, Cambridge Audio, Dell, Denon, EarFun, EPOS, Fairphone, GOBOULT, Google Pixel Buds,
hoco, Huawei, Jabra, JBL, KZ, Lenovo, Moondrop, Motorola, Philips, QCY, Samsung, Sennheiser, Shokz, Skullcandy, Sony,
SOUNDPEATS, Technics, Teufel, TOZO, UGREEN, vivo, Walker's and Yandex.

- **Nobody has tried any of them with Aerobuds yet.** PairFree's users have tried some of the models with PairFree. The app
  says "not yet tested" next to each.
- Which settings appear depends on the model and on what it reports.
- JBL, QCY, TOZO, KZ, Moondrop, most Walker's and some Baseus, boAt, Sennheiser and Skullcandy models may have to be found with a Bluetooth scan first. Before
  Android 12 a scan needs the location permission, which Aerobuds never asks for, so models that need one work from Android 12.
- Left out on purpose: factory reset, pairing, restart and power off, firmware, renaming, hearing tests and sending files.

## Pictures

Unlisted headsets are taken for a neckband, headphones or earbuds by name (`Shape` in `headset/Support.kt`), because none
of them says which it is. This decides the picture and, for neckbands, how the buttons are described.

## OnePlus

- Buds 3, 3V, 4, N, V, Z2, Ace, Ace 2, Ace 3, Pro, Pro 2, Pro 2R, Pro 3, Pro 4, Clip; Open Buds, Flow Buds; Nord Buds 2, 2r, 3, 3r, 3 Pro, 4,
  4 Pro, CE; Bullets Wireless Z2 ANC, Z3.
- Models number their noise modes differently. For a OnePlus or OPPO model that is not listed, noise control and presets are
  left out, because a wrong number would switch to something else.
- **Some models may refuse changes.** Owners report that several take them only from an app that signs in with OnePlus's
  own token. Aerobuds does not do that. It then says that the headset refused or did not keep the change.
- Learned from the notes of [oneplus-buds-omarchy](https://github.com/GazzasaurusRex/oneplus-buds-omarchy) (MIT) and
  [EncoDeck](https://github.com/TIANLI0/EncoDeck) (GPL). No code of either is used here.

## AirPods

- **The phone must be able to open Apple's channel.** Before Android 17 many phones have a Bluetooth fault that prevents
  it. Some makers fixed it earlier: OPPO and OnePlus with version 16, realme with realme UI 7, Pixel with a 2026 update.
- **Android has no public call for this channel.** `bt/Sockets.kt` uses a hidden one through
  [AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass). It is used for AirPods only. **Google Play
  does not allow hidden APIs**, so a version for Google Play has to leave AirPods out.
- AirPods confirm only noise control changes. For other settings Aerobuds shows what it sent; Refresh reconnects and
  reads back what the AirPods really hold.
- Not possible without root, because the AirPods accept it only from Apple devices: hearing aid, custom transparency and
  automatic switching between devices.
- The message format was learned from the notes of [LibrePods](https://github.com/kavishdevar/librepods) and
  [CAPod](https://github.com/d4rken-org/capod). Both are under the GPL, so none of their code is used here.

## soundcore

- Earbuds: Liberty 2 Pro, 2 Pro+, 3 Pro, 4, 4 NC, 4 Pro, 5, Air 2 Pro; Life Dot 2S, Dot 2 NC, A2 NC, Note 3, Note 3S, P2 Mini,
  P3; Space A40; A20i, A30i, P20i, P25i, P30i, P31i, P40i, R50i, R50i NC, R60i NC; Sport X20; Vortex; Sleep A30.
- Open earphones: AeroClip, C30i, C50i, V20i.
- Headphones: Life 2 Neo, Q30, Q35, Tune, Tune Pro; Q11i, Q20i; Space 2, One, One Pro, Q45.
- A model that is not listed says so and falls back to Fast Pair or the standard features. Speakers are not supported.
- The headset says its model with its serial number. Aerobuds uses that number for nothing else and does not show it.
- With earbuds, the equalizer can be changed only while both are connected.
- Changing the equalizer switches off HearID, the maker's hearing test, and spatial audio on some models; so does the
  maker's app. HearID itself, and the alarms and sleep sounds of the Sleep A30, need the maker's app.
- The message format was learned from [OpenSCQ30](https://github.com/Oppzippy/OpenSCQ30), and that of HONOR from
  [OpenFreebuds](https://github.com/melianmiko/OpenFreebuds). Both are under the GPL, so none of their code is used here.

## oraimo

The FreePods 4 speak openly; how was learned from
[omarchy-oraimo-freepods](https://github.com/karem505/omarchy-oraimo-freepods). Most other oraimo models only talk after a
secret handshake with the maker's app. Aerobuds does not imitate that, so those get the standard features.

## Nothing and CMF

- Nothing Ear (1), (2), (3), (3a), (a), (open), (stick), Ear; Headphone (1), (1) Pro, (a).
- CMF Buds, Buds 2, 2 Plus, 2a, Neo, Pro, Pro 2; Clip Pro, Neckband Pro, Headphone Pro. Some have several versions.
- The headset says which model it is. One that is not listed gets battery, ringing, noise control, wear detection and low lag mode.
- Left out: hearing tests and Dirac or "personal sound" measurements (only switching the result on and off), lights of the
  Ear (1), button actions that need a Nothing phone, and firmware updates.
- Learned from the notes of [ear-web](https://github.com/radiance-project/ear-web),
  [ear-desktop](https://github.com/DiegoLikesPizza/ear-desktop), [EarA](https://github.com/oneydef/EarA), [BudsLink](https://github.com/maniacx/BudsLink) and
  [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge). They are under the GPL or AGPL, so none of their code is used here.

## Edifier

- Models number their settings differently. Noise control is shown only if the headset uses
  one of the four known numberings, because a wrong number would switch to something else.
- Presets: W820NB double gold, W830NB, W200BT Plus, Free Pro. Switch-off time: W820NB, W200BT Plus. Noise button, prompt volume and
  LDAC: W820NB double gold.
- **Some models, reportedly the X5 Pro and Lolli Pods Pro, listen only on a low-energy channel** that an app has to search for.
  That needs one more permission, so Aerobuds leaves it out. Those get Fast Pair or the standard features.
- If a headset hangs up when it is asked something, tap Connect: Aerobuds leaves that question out until it is restarted.
- Learned from [mEDIFIER](https://github.com/wh201906/mEDIFIER) (MIT) and the notes of HyperEars, BudsLink and EncoDeck (GPL). No code of
  any of them is used here.

## Xiaomi and Redmi

- What they give any app is used: battery of each earbud, ringing, firmware and, if they report it, the noise mode, over
  Fast Pair. No sign-in is needed for that. The phone equalizer works too.
- Their other settings are behind a lock between the earbuds and Xiaomi's own app. It is not about your account: the
  earbuds keep those settings for an app that passes Xiaomi’s own check. Aerobuds does not break or imitate that lock.
