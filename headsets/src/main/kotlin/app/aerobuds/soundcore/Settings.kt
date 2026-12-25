package app.aerobuds.soundcore

import app.aerobuds.headset.*

// Everything that is one switch or a few values, in the order in which it is shown.

private fun tile(field: String, page: Page, title: String, command: Int) = Group(field, 1, page, null, command, switch(title))

/** Setting the equalizer ends spatial audio, and the maker's app switches it off in no other way. */
private fun spatial(field: String, card: String, vararg items: Item, message: (ByteArray) -> ByteArray) =
    Group(field, items.size, Page.SOUND, card, 0x1081, *items) { s, new ->
        if (new.u(0) == 0) s.model.equalizer?.again(s) ?: Message(0x1081, message(new)) else Message(0x1081, message(new))
    }

private fun Item.whenOn() = only { it.u(0) == 1 }

private fun switchedOff(field: String, vararg minutes: Int) = Group(field, 2, Page.DEVICE, "Switch off when not connected", 0x0186, timer(*minutes))

private val STEPS = options(4 to "Off", 1 to "Noise cancelling", 2 to "Transparency")

/** Which modes the button steps through. With [twice] the number is kept for both earbuds and for one alone. */
private fun cycle(field: String, twice: Boolean) = Group(
    field, 1, Page.CONTROLS, "Noise control button", 0x0682,
    Item({ it.u(0) and 7 }, { b, v -> b[0] = (if (twice) v * 0x11 else v).toByte() }, { id, v -> Steps(id, STEPS, v, 2) }),
    note = "Modes that the button steps through.",
)

private val COLOURS = arrayOf(
    0xFFFFFF to "White", 0xFF0000 to "Red", 0xFF8000 to "Orange", 0xFFFF00 to "Yellow", 0x00FF00 to "Green",
    0x00FFFF to "Turquoise", 0x0000FF to "Blue", 0x8000FF to "Purple", 0xFF00FF to "Pink",
)

internal val SETTING_GROUPS = listOf(
    // Sound
    spatial(
        "spatial:liberty4", "Spatial audio", switch("On"), pick("Made for", 0 to "Music", 1 to "Films", at = 2).whenOn(),
        pick("Sound", 1 to "Stays in place", 2 to "Follows your head", at = 1).whenOn(),
    ) { it },
    spatial(
        "spatial:liberty4pro", "Spatial audio", switch("On"), pick("Made for", 0 to "Music", 1 to "Podcasts", 2 to "Films", 3 to "Games", at = 2).whenOn(),
        pick("Sound", 1 to "Stays in place", 2 to "Follows your head", at = 1).only { it.u(0) == 1 && it.u(2) == 0 },
    ) { it },
    spatial("spatial:p31i", "Spatial audio", switch("On"), pick("Made for", 0 to "Music", 2 to "Films", 3 to "Games", at = 1).whenOn()) { bytes(it.u(0), 0, it.u(1)) },
    Group("immersive", 1, Page.SOUND, "3D surround", 0x1281, pick("", 0 to "Off", 2 to "Films", 1 to "Games")),
    tile("surround", Page.SOUND, "3D surround", 0x0286),
    tile("dolby", Page.SOUND, "Dolby Audio", 0x0286),
    tile("ldac", Page.SOUND, "LDAC", 0x01FF),
    tile("leak", Page.SOUND, "Make up for a loose fit", 0x1086),
    tile("earcanal", Page.SOUND, "Fit noise cancelling to your ears", 0x0390),
    tile("sidetone", Page.SOUND, "Hear yourself in calls", 0x0184),
    Group("balance", 1, Page.SOUND, "Balance", 0x108C, slide("Left to right", -6..6, zero = 100)),
    // The third byte, how often the shown level is measured, is not sent.
    Group("loud", 3, Page.SOUND, "Protect your hearing", 0x2082, switch("Limit the volume"), slide("Limit", 75..100, at = 1, step = 5, unit = " dB").whenOn()) { _, new ->
        Message(0x2082, new.copyOf(2))
    },

    // Controls
    Group("double:bass", 1, Page.CONTROLS, "Double press", 0x0481, pick("", 7 to "Extra bass", 15 to "Off")) { _, new -> Message(0x0481, bytes(0, 0) + new) },
    Group(
        "long:space2", 1, Page.CONTROLS, "Press and hold", 0x0461,
        pick("", 5 to "Voice assistant", 11 to "Anka", 10 to "Translation", 13 to "Nap mode", 15 to "Off", style = Choice.Style.LIST),
    ) { _, new -> Message(0x0461, bytes(0, 1) + new) },
    cycle("cycle", twice = false),
    cycle("cycle:twice", twice = true),
    tile("game", Page.CONTROLS, "Game mode", 0x0187),
    tile("game:new", Page.CONTROLS, "Game mode", 0x1085),
    Group("game:p30i", 1, Page.CONTROLS, null, 0x0187, switch("Game mode"), works = { s -> s.firmware().let { it != null && it >= "01.60" } }),
    tile("wear", Page.CONTROLS, "Pause when taken out", 0x0181),
    Group("untouchable", 1, Page.CONTROLS, null, 0x1094, inverted("Touch controls")),
    tile("lock", Page.CONTROLS, "Touch lock", 0x0486),
    tile("tone", Page.CONTROLS, "Touch sounds", 0x0183),
    Group("press", 1, Page.CONTROLS, "Press sensitivity", 0x0485, slide("Sensitivity", 0..4)),
    Group("easychat", 1, Page.CONTROLS, "Talk without taking them out", 0x109D, switch("Transparency when you speak")) { s, new ->
        Message(0x109D, new + (s.read("easychat:wait") ?: bytes(0)))
    },
    Group("easychat:wait", 1, Page.CONTROLS, "Talk without taking them out", 0x109D, pick("Goes back after", 0 to "5 s", 1 to "10 s", 2 to "15 s")) { s, new ->
        Message(0x109D, (s.read("easychat") ?: bytes(0)) + new)
    },

    // Device
    tile("dual", Page.DEVICE, "Connect two devices", 0x0B84),
    tile("lowbattery", Page.DEVICE, "Low battery warning", 0x1082),
    tile("lowbattery:headphones", Page.DEVICE, "Low battery warning", 0x01AF),
    tile("voice", Page.DEVICE, "Voice prompts", 0x0190),
    tile("voice:noise", Page.DEVICE, "Say the noise mode", 0x01AE),
    tile("prompt:noise", Page.DEVICE, "Sound when the noise mode changes", 0x1083),
    tile("prompt:cancelling", Page.DEVICE, "Sound for noise cancelling", 0x1077),
    tile("prompt:off", Page.DEVICE, "Sound when switching off", 0x109E),
    tile("prompt:listening", Page.DEVICE, "Sound when the mode changes", 0x109F),
    tile("weartone", Page.DEVICE, "Sound when put in", 0x018C),
    tile("cancelling", Page.NOISE, "Noise cancelling", 0x0687),
    tile("calls", Page.DEVICE, "Calls in Bluetooth mode", 0x1075),
    tile("anka", Page.DEVICE, "Listen for “Hey Anka”", 0x1883),
    switchedOff("off:30", 30, 60, 90, 120),
    switchedOff("off:10", 10, 20, 30, 60),
    switchedOff("off:5", 5, 10, 30, 60),
    switchedOff("off:long", 30, 60, 180, 300),
    Group(
        "lights", 7, Page.DEVICE, "Lights", 0,
        switch("On").alone(0x0E87, 0..0),
        pick("Light", 0 to "Steady", 1 to "Breathing", 2 to "Flashing", 3 to "With the music", at = 3).whenOn().alone(0x0E86, 3..3),
        Item({ (it.u(4) shl 16) or (it.u(5) shl 8) or it.u(6) }, { b, v -> b[4] = (v shr 16).toByte(); b[5] = (v shr 8).toByte(); b[6] = v.toByte() }, { id, v ->
            Choice(id, "Colour", options(*COLOURS), v)
        }).whenOn().alone(0x0E85, 4..6),
        slide("Brightness", 1..10, at = 1).whenOn().alone(0x0E82, 1..1),
        slide("Off after", 1..120, at = 2, unit = " min").whenOn().alone(0x0E84, 2..2),
    ),
    Group("case:shows", 4, Page.DEVICE, "On the case", 0x0787, switch("Moving picture"), switch("Camera button", at = 1), switch("Find the earbuds", at = 2), switch("Spatial audio", at = 3)),
    Group("case:language", 1, Page.DEVICE, "Language of the case", 0x078A, pick("", 1 to "English", 2 to "中文", 0 to "日本語")),
)

internal val GROUPS: Map<String, Group> = (NOISE_GROUPS + SETTING_GROUPS).associateBy { it.field }
