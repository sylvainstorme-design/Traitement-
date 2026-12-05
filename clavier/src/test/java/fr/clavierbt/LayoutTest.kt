package fr.clavierbt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vérifie que le texte est traduit en bonnes touches pour un PC réglé en AZERTY français. */
class LayoutTest {

    private fun keys(text: String) = Layout.strokesFor(text).first
    private fun one(ch: String) = keys(ch).single()

    @Test fun lettres() {
        assertEquals(Stroke(0x14), one("a"))           // A est à la place du Q américain
        assertEquals(Stroke(0x14, Hid.L_SHIFT), one("A"))
        assertEquals(Stroke(0x1A), one("z"))
        assertEquals(Stroke(0x04), one("q"))
        assertEquals(Stroke(0x33), one("m"))
        assertEquals(Stroke(0x1D), one("w"))
    }

    @Test fun chiffresEtSymboles() {
        assertEquals(Stroke(0x1E, Hid.L_SHIFT), one("1"))
        assertEquals(Stroke(0x27, Hid.L_SHIFT), one("0"))
        assertEquals(Stroke(0x1E), one("&"))
        assertEquals(Stroke(0x1F), one("é"))
        assertEquals(Stroke(0x27, Hid.R_ALT), one("@"))
        assertEquals(Stroke(0x08, Hid.R_ALT), one("€"))
        assertEquals(Stroke(0x37, Hid.L_SHIFT), one("/"))
        assertEquals(Stroke(0x36, Hid.L_SHIFT), one("."))
        assertEquals(Stroke(0x10), one(","))
        assertEquals(Stroke(0x10, Hid.L_SHIFT), one("?"))
        assertEquals(Stroke(0x2C), one(" "))
        assertEquals(Stroke(0x28), one("\n"))
    }

    @Test fun lettresAccentueesParToucheMorte() {
        assertEquals(listOf(Stroke(0x2F), Stroke(0x08)), keys("ê"))
        assertEquals(listOf(Stroke(0x2F, Hid.L_SHIFT), Stroke(0x0C)), keys("ï"))
        assertEquals(listOf(Stroke(0x2F), Stroke(0x12, Hid.L_SHIFT)), keys("Ô"))
    }

    @Test fun touchesMortesSeules() {
        // ^ seul : touche morte puis espace.
        assertEquals(listOf(Stroke(0x2F), Stroke(0x2C)), keys("^"))
        assertEquals(listOf(Stroke(0x1F, Hid.R_ALT), Stroke(0x2C)), keys("~"))
    }

    @Test fun ponctuationTypographique() {
        assertEquals(keys("'"), keys("’"))
        assertEquals(keys("\""), keys("«"))
        assertEquals(keys("..."), keys("…"))
        assertEquals(keys("oe"), keys("œ"))
        assertEquals(keys("E"), keys("É"))
    }

    @Test fun toutLeTexteCourantEstTapable() {
        // Tous les caractères ASCII imprimables et les lettres françaises usuelles.
        val ascii = (32..126).map { it.toChar() }.joinToString("")
        val fr = "àâäçéèêëîïôöùûüÿÀÂÇÉÈÊËÎÏÔÙÛÜ€£µ§°²"
        val (_, skipped) = Layout.strokesFor(ascii + fr)
        assertEquals(0, skipped)
    }

    @Test fun caracteresImpossiblesComptes() {
        val (strokes, skipped) = Layout.strokesFor("ok 😀")
        assertTrue(skipped > 0)
        assertEquals(keys("ok "), strokes)
    }

    @Test fun chaqueToucheAUnCodeValide() {
        for (row in Layout.rows) for (k in row) {
            if (k.kind == Key.Kind.MOD) assertTrue(k.label, k.mod != 0)
            else assertTrue(k.label, k.usage in 0x04..0x65)
        }
    }
}
