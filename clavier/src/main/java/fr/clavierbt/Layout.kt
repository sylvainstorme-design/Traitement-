package fr.clavierbt

import java.text.Normalizer

/**
 * Une touche du clavier à l'écran.
 * usage = code de la touche physique envoyé au PC ; le PC (réglé en français AZERTY)
 * en déduit le caractère, exactement comme avec un vrai clavier.
 */
data class Key(
    val label: String,
    val usage: Int = 0,
    val weight: Float = 1f,
    val base: String? = null,
    val shift: String? = null,
    val altgr: String? = null,
    val mod: Int = 0,          // touche spéciale (Maj, Ctrl...) : bit de modificateur
    val kind: Kind = Kind.CHAR,
) {
    enum class Kind { CHAR, LETTER, ACTION, MOD }
}

object Layout {

    private fun c(base: String, usage: Int, shift: String? = null, altgr: String? = null) =
        Key(base, usage, 1f, base, shift, altgr)

    private fun l(letter: Char, usage: Int, altgr: String? = null) =
        Key(letter.uppercase(), usage, 1f, letter.toString(), letter.uppercase(), altgr, kind = Key.Kind.LETTER)

    private fun a(label: String, usage: Int, weight: Float = 1f) =
        Key(label, usage, weight, kind = Key.Kind.ACTION)

    private fun m(label: String, bit: Int, weight: Float) =
        Key(label, 0, weight, mod = bit, kind = Key.Kind.MOD)

    /** Clavier français AZERTY, comme sur un PC portable. */
    val rows: List<List<Key>> = listOf(
        listOf(
            a("Échap", 0x29, 1.2f),
            a("F1", 0x3A), a("F2", 0x3B), a("F3", 0x3C), a("F4", 0x3D),
            a("F5", 0x3E), a("F6", 0x3F), a("F7", 0x40), a("F8", 0x41),
            a("F9", 0x42), a("F10", 0x43), a("F11", 0x44), a("F12", 0x45),
            a("Impr", 0x46), a("Inser", 0x49), a("Début", 0x4A), a("Fin", 0x4D),
            a("Pg↑", 0x4B), a("Pg↓", 0x4E), a("Suppr", 0x4C, 1.2f),
        ),
        listOf(
            c("²", 0x35),
            c("&", 0x1E, "1"), c("é", 0x1F, "2", "~"), c("\"", 0x20, "3", "#"),
            c("'", 0x21, "4", "{"), c("(", 0x22, "5", "["), c("-", 0x23, "6", "|"),
            c("è", 0x24, "7", "`"), c("_", 0x25, "8", "\\"), c("ç", 0x26, "9", "^"),
            c("à", 0x27, "0", "@"), c(")", 0x2D, "°", "]"), c("=", 0x2E, "+", "}"),
            a("⌫", 0x2A, 1.8f),
        ),
        listOf(
            a("Tab ⇥", 0x2B, 1.4f),
            l('a', 0x14), l('z', 0x1A), l('e', 0x08, "€"), l('r', 0x15), l('t', 0x17),
            l('y', 0x1C), l('u', 0x18), l('i', 0x0C), l('o', 0x12), l('p', 0x13),
            c("^", 0x2F, "¨"), c("$", 0x30, "£", "¤"),
            a("Entrée ↵", 0x28, 1.4f),
        ),
        listOf(
            a("Verr.Maj", 0x39, 1.7f),
            l('q', 0x04), l('s', 0x16), l('d', 0x07), l('f', 0x09), l('g', 0x0A),
            l('h', 0x0B), l('j', 0x0D), l('k', 0x0E), l('l', 0x0F), l('m', 0x33),
            c("ù", 0x34, "%"), c("*", 0x32, "µ"),
            a("Entrée ↵", 0x28, 1.1f),
        ),
        listOf(
            m("Maj ⇧", Hid.L_SHIFT, 1.8f),
            c("<", 0x64, ">"),
            l('w', 0x1D), l('x', 0x1B), l('c', 0x06), l('v', 0x19), l('b', 0x05), l('n', 0x11),
            c(",", 0x10, "?"), c(";", 0x36, "."), c(":", 0x37, "/"), c("!", 0x38, "§"),
            a("↑", 0x52),
            a("Menu", 0x65),
        ),
        listOf(
            m("Ctrl", Hid.L_CTRL, 1.3f),
            m("⊞ Win", Hid.L_WIN, 1.1f),
            m("Alt", Hid.L_ALT, 1.1f),
            a("Espace", 0x2C, 6.1f),
            m("AltGr", Hid.R_ALT, 1.1f),
            m("Ctrl", Hid.R_CTRL, 1.1f),
            a("←", 0x50), a("↓", 0x51), a("→", 0x4F),
        ),
    )

    private const val DEAD_CIRC = 0x2F // touche ^ (touche morte)

    /** Caractère -> touche(s) à taper, déduit du clavier ci-dessus. */
    private val charMap: Map<Char, List<Stroke>> = buildMap {
        for (row in rows) for (k in row) {
            k.base?.singleOrNull()?.let { putIfAbsent(it, listOf(Stroke(k.usage))) }
            k.shift?.singleOrNull()?.let { putIfAbsent(it, listOf(Stroke(k.usage, Hid.L_SHIFT))) }
            k.altgr?.singleOrNull()?.let { putIfAbsent(it, listOf(Stroke(k.usage, Hid.R_ALT))) }
        }
        put(' ', listOf(Stroke(0x2C)))
        put('\n', listOf(Stroke(0x28)))
        put('\t', listOf(Stroke(0x2B)))
        // Touches mortes : suivies d'une espace pour obtenir le caractère seul.
        // (^ et ¨ passent par leur propre touche, pas par AltGr + ç.)
        put('^', listOf(Stroke(DEAD_CIRC), Stroke(0x2C)))
        put('¨', listOf(Stroke(DEAD_CIRC, Hid.L_SHIFT), Stroke(0x2C)))
        for (ch in listOf('~', '`')) get(ch)?.let { put(ch, it + Stroke(0x2C)) }
        // Lettres accentuées par la touche morte ^ ou ¨.
        for ((acc, plain) in listOf("âêîôû" to "aeiou", "ÂÊÎÔÛ" to "AEIOU")) {
            acc.forEachIndexed { i, ch -> put(ch, listOf(Stroke(DEAD_CIRC)) + get(plain[i])!!) }
        }
        for ((acc, plain) in listOf("äëïöüÿ" to "aeiouy", "ÄËÏÖÜ" to "AEIOU")) {
            acc.forEachIndexed { i, ch -> put(ch, listOf(Stroke(DEAD_CIRC, Hid.L_SHIFT)) + get(plain[i])!!) }
        }
    }

    /** Remplace la ponctuation « typographique » par ce que le clavier sait taper. */
    private val replacements = mapOf(
        '’' to "'", '‘' to "'", '“' to "\"", '”' to "\"", '«' to "\"", '»' to "\"",
        ' ' to " ", ' ' to " ", '–' to "-", '—' to "-", '…' to "...",
        'œ' to "oe", 'Œ' to "OE", 'æ' to "ae", 'Æ' to "AE",
    )

    /** Convertit un texte en touches. Renvoie aussi le nombre de caractères impossibles à taper. */
    fun strokesFor(text: String): Pair<List<Stroke>, Int> {
        val out = ArrayList<Stroke>()
        var skipped = 0
        for (ch in text.replace("\r\n", "\n")) {
            val s = replacements[ch] ?: ch.toString()
            for (c2 in s) {
                val st = charMap[c2]
                    // Majuscules accentuées (É, À...) : on tape la lettre sans accent.
                    ?: charMap[Normalizer.normalize(c2.toString(), Normalizer.Form.NFD)[0]]
                if (st != null) out.addAll(st) else skipped++
            }
        }
        return out to skipped
    }
}
