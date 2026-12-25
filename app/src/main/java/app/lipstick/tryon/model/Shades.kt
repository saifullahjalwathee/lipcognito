package app.lipstick.tryon.model

/** A lipstick colour as it looks in normal light, written as 0xRRGGBB. */
data class Shade(val name: String, val rgb: Int)

/** What to paint: a colour, and how strongly from 0 (bare lips) to 1 (full cover). */
data class Look(val rgb: Int, val intensity: Float)

val SHADES = listOf(
    Shade("Classic Red", 0xB3122A),
    Shade("Scarlet", 0xC8201F),
    Shade("Cherry", 0x8E0F26),
    Shade("Wine", 0x641526),
    Shade("Brick", 0x9A3B2E),
    Shade("Burnt Orange", 0xB9502B),
    Shade("Tangerine", 0xE0642F),
    Shade("Coral", 0xE2604F),
    Shade("Salmon", 0xE58A78),
    Shade("Peach", 0xD9836A),
    Shade("Beige", 0xC08F76),
    Shade("Nude Rose", 0xB56A63),
    Shade("Dusty Rose", 0xBE7278),
    Shade("Soft Pink", 0xD77A8B),
    Shade("Bubblegum", 0xE57FA6),
    Shade("Hot Pink", 0xD12C6A),
    Shade("Fuchsia", 0xB81E72),
    Shade("Orchid", 0xA9559A),
    Shade("Mauve", 0xA0606F),
    Shade("Berry", 0x7A1F45),
    Shade("Plum", 0x5A1E3F),
    Shade("Cocoa", 0x6E3B2F),
    Shade("Espresso", 0x45241F),
    Shade("Noir", 0x1E1417),
)
