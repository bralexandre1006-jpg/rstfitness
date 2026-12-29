package com.alexandre.rstfitness

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JourCoeurTest {
    @Test
    fun jourSansMesure() {
        val j = JourCoeur(IntArray(0), IntArray(0), null)
        assertTrue(j.vide)
        assertEquals(0, j.moyenne)
        assertEquals(72, j.tranches.size)
        assertArrayEquals(IntArray(4), j.zones)
    }

    @Test
    fun tranchesDeVingtMinutes() {
        val j = JourCoeur(intArrayOf(0, 19, 20, 1439), intArrayOf(60, 80, 100, 55), 52)
        assertEquals(60..80, j.tranches[0])
        assertEquals(100..100, j.tranches[1])
        assertNull(j.tranches[2])
        assertEquals(55..55, j.tranches[71])
        assertEquals(100, j.max)
    }

    @Test
    fun montreRetireeNeComptePasDansLesZones() {
        val minutes = IntArray(20) { if (it < 10) it else 600 + it }
        val j = JourCoeur(minutes, IntArray(20) { 65 }, null)
        assertEquals(21, j.zones[0])
        assertEquals(21, j.zones.sum())
    }

    @Test
    fun limitesDesZones() = assertEquals(listOf(0, 1, 1, 2, 2, 3), listOf(69, 70, 99, 100, 139, 140).map { JourCoeur.zone(it) })
}
