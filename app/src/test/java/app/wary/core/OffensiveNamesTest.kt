package app.wary.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OffensiveNamesTest {
    @Test
    fun `slurs are caught however they are spelled out`() {
        listOf(
            "NIGGER / SOL",
            "n1gg3r / SOL",
            "N I G G E R / SOL",
            "nig\u200Bger coin / SOL",
            "Nïggér / SOL",
            "ＮＩＧＧＥＲ / SOL",
            "nlgga / SOL",
            "FAG / SOL",
            "\$F4G / SOL",
            "faggots / SOL",
            "KIKE / SOL",
            "KIKE! / SOL",
            "FAG69 / SOL",
            "BIGNIGGA / SOL",
            "Spic Inu / SOL",
        ).forEach { assertTrue(it, OffensiveNames.isOffensive(it)) }
    }

    @Test
    fun `ordinary names that share a few letters stay`() {
        listOf(
            "BONK / SOL",
            "SKR / USDC",
            "Spicy Cat / SOL",
            "Kikeriki / SOL",
            "Raccoon / SOL",
            "NIGER / SOL",
            "Night Shift / SOL",
            "Big German / SOL",
            "Chinkara / SOL",
            "Retardio / SOL",
            "Sniggering Cat / SOL",
            "Niggardly / SOL",
            "Drag Head / SOL",
            "Wet Backpack / SOL",
            "QRL / SOL",
        ).forEach { assertFalse(it, OffensiveNames.isOffensive(it)) }
        assertFalse(OffensiveNames.isOffensive(null))
        assertFalse(OffensiveNames.isOffensive(" "))
    }
}
