package io.github.panperyskop.burrow.terminal

class Palette(val name: String, val back: Int, val fore: Int, val cursor: Int, val selection: Int, vararg val colors: Int)

private fun rgb(hex: Int) = hex or (0xFF shl 24)

val Palettes: List<Palette> = listOf(
    Palette(
        "Burrow", rgb(0x14121C), rgb(0xEAE6F5), rgb(0xA99BFF), 0x59A99BFF,
        rgb(0x2B283A), rgb(0xFF7E67), rgb(0x7FDCA4), rgb(0xF5C86B), rgb(0x7CB8FF), rgb(0xC9A2FF), rgb(0x6FDCE0), rgb(0xD9D4E8),
        rgb(0x6E6786), rgb(0xFF9D8A), rgb(0xA3EEC0), rgb(0xFFDC95), rgb(0xA5CFFF), rgb(0xDEC2FF), rgb(0x9CEBEE), rgb(0xFFFFFF),
    ),
    Palette(
        "Midnight", rgb(0x141729), rgb(0xE6E8F0), rgb(0xF2F2F2), 0x5A5082FF,
        rgb(0x23263A), rgb(0xF2546E), rgb(0x4FD18B), rgb(0xF5C451), rgb(0x5B9BFF), rgb(0xC77DFF), rgb(0x43D3E0), rgb(0xD6D9E6),
        rgb(0x5A6080), rgb(0xFF7A8F), rgb(0x7EE6A8), rgb(0xFFDA7A), rgb(0x8AB8FF), rgb(0xDCA6FF), rgb(0x7DE8F0), rgb(0xFFFFFF),
    ),
    Palette(
        "Graphite", rgb(0x1C1C1E), rgb(0xDDDDDD), rgb(0xFFCC00), 0x3CFFCC00,
        rgb(0x2C2C2E), rgb(0xFF453A), rgb(0x32D74B), rgb(0xFFD60A), rgb(0x0A84FF), rgb(0xBF5AF2), rgb(0x64D2FF), rgb(0xC7C7CC),
        rgb(0x636366), rgb(0xFF6961), rgb(0x5BE37A), rgb(0xFFE04D), rgb(0x409CFF), rgb(0xDA8FFF), rgb(0x8EDFFF), rgb(0xFFFFFF),
    ),
    Palette(
        "Forest", rgb(0x0F1A14), rgb(0xCFE8D6), rgb(0x7CFFB2), 0x3C7CFFB2,
        rgb(0x1B2B22), rgb(0xE06C75), rgb(0x7CFFB2), rgb(0xE5C07B), rgb(0x61AFEF), rgb(0xC678DD), rgb(0x56B6C2), rgb(0xABB2BF),
        rgb(0x3E5446), rgb(0xFF8A94), rgb(0xA5FFCB), rgb(0xFFD899), rgb(0x8CC8FF), rgb(0xE0A3F0), rgb(0x86D3DC), rgb(0xFFFFFF),
    ),
    Palette(
        "Dusk", rgb(0x1E1B2E), rgb(0xE4DFF5), rgb(0xF5A8FF), 0x46BE8CFF,
        rgb(0x2A2640), rgb(0xFF6E8A), rgb(0x8EE6A1), rgb(0xF7D48B), rgb(0x8FA8FF), rgb(0xD79BFF), rgb(0x7FE0E6), rgb(0xCFC8E6),
        rgb(0x56507A), rgb(0xFF94AA), rgb(0xB0F2BE), rgb(0xFFE3AA), rgb(0xB2C3FF), rgb(0xE7BEFF), rgb(0xA6EDF1), rgb(0xFFFFFF),
    ),
    Palette(
        "Ocean", rgb(0x0E1A24), rgb(0xCFE3F0), rgb(0x5CC8FF), 0x3C5CC8FF,
        rgb(0x16283A), rgb(0xF07178), rgb(0x4FD1A5), rgb(0xF2C66D), rgb(0x4FA8FF), rgb(0xB48EFF), rgb(0x3FD7E5), rgb(0xB8CCDA),
        rgb(0x3B5468), rgb(0xFF8F95), rgb(0x7FE3C0), rgb(0xFFDA94), rgb(0x82C2FF), rgb(0xCBB0FF), rgb(0x7AE6EF), rgb(0xFFFFFF),
    ),
    Palette(
        "Ember", rgb(0x1C1512), rgb(0xEBDDD0), rgb(0xFFB86B), 0x3CFFA05A,
        rgb(0x2B211C), rgb(0xF26D5B), rgb(0xB8D47A), rgb(0xF5B84E), rgb(0x7DA8E8), rgb(0xD98FC7), rgb(0x7CCFBF), rgb(0xD8C8B8),
        rgb(0x5C4A40), rgb(0xFF8C7A), rgb(0xCFE59C), rgb(0xFFCD78), rgb(0xA3C2F2), rgb(0xEBB0DD), rgb(0xA0E0D3), rgb(0xFFF8F0),
    ),
    Palette(
        "Mono", rgb(0x111111), rgb(0xD4D4D4), rgb(0xFFFFFF), 0x32FFFFFF,
        rgb(0x1E1E1E), rgb(0xE5E5E5), rgb(0xBDBDBD), rgb(0xDADADA), rgb(0xA8A8A8), rgb(0xC4C4C4), rgb(0xB0B0B0), rgb(0xD4D4D4),
        rgb(0x5A5A5A), rgb(0xFFFFFF), rgb(0xD8D8D8), rgb(0xF0F0F0), rgb(0xC8C8C8), rgb(0xE0E0E0), rgb(0xCCCCCC), rgb(0xFFFFFF),
    ),
    Palette(
        "Paper (light)", rgb(0xFAFAF7), rgb(0x2B2B2B), rgb(0x2B6CFF), 0x3C2B6CFF,
        rgb(0x2B2B2B), rgb(0xC92A2A), rgb(0x2B8A3E), rgb(0xB7791F), rgb(0x1C5FD4), rgb(0x8E3FC9), rgb(0x0F8A99), rgb(0xBFBFBF),
        rgb(0x6B6B6B), rgb(0xE03131), rgb(0x37B24D), rgb(0xD9A31A), rgb(0x3B7BFF), rgb(0xAE5FE6), rgb(0x15AABF), rgb(0x8A8A8A),
    ),
)

fun paletteOf(name: String): Palette = Palettes.find { it.name == name } ?: Palettes.first()

private val Steps = intArrayOf(0, 95, 135, 175, 215, 255)

fun Palette.color(code: Int, default: Int): Int = when {
    code < 0 -> default
    code < 16 -> colors[code]
    code < 232 -> (code - 16).let { rgb((Steps[it / 36] shl 16) or (Steps[it / 6 % 6] shl 8) or Steps[it % 6]) }
    code < 256 -> (8 + (code - 232) * 10).let { rgb((it shl 16) or (it shl 8) or it) }
    else -> rgb(code and 0xFFFFFF)
}
