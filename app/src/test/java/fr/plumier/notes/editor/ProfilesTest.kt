package fr.plumier.notes.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class ProfilesTest {
    @Test
    fun allerRetourGardeTypesEtOrdre() {
        val list = listOf(
            Profile("B « maths »", mapOf("floatingBar" to true, "penColor" to -1, "penWidth" to 3f, "pens" to "a,\"b\"")),
            Profile("A", emptyMap()),
        )
        assertEquals(list, decodeProfiles(encodeProfiles(list)))
    }

    @Test
    fun seuleLaListeBlanchePasse() {
        assertEquals(mapOf("theme" to "DARK"), snapshotOf(mapOf("theme" to "DARK", "library_sort" to "NAME", "readOnly_3" to true, "tool" to "PEN")))
    }

    @Test
    fun entreeAbimeeIgnoree() {
        val s = """[3,{"name":"x"},{"name":"ok","values":{"penWidth":["f","gros"],"calc":["b","false"],"tool":["s","PEN"],"tint":5}}]"""
        assertEquals(listOf(Profile("ok", mapOf("calc" to false))), decodeProfiles(s))
        assertEquals(emptyList<Profile>(), decodeProfiles("{pas du json"))
        assertEquals(emptyList<Profile>(), decodeProfiles(null))
    }

    @Test fun changerDeStyloResteLaMemeConfiguration() {
        val p = Profile("Cours", mapOf("penActive" to 0, "calc" to true))
        assertTrue(p.matches(mapOf("penActive" to 2, "calc" to true, "pagePill" to true)))
        assertFalse(p.matches(mapOf("penActive" to 0, "calc" to false)))
        assertFalse(p.matches(mapOf("calc" to true, "barBottom" to true))) // réglage absent de la configuration : vaut son défaut
    }
}
