package fr.plumier.notes.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldersTest {
    @Test fun cleanTrimsAndDropsEmptySegments() {
        assertEquals("Maths/Algèbre", Folders.clean(" Maths / /Algèbre/ "))
        assertEquals("", Folders.clean(" / "))
        assertEquals("a", Folders.clean("a"))
    }

    @Test fun parentAndName() {
        assertEquals("a", Folders.parent("a/b"))
        assertEquals("", Folders.parent("a"))
        assertEquals("b", Folders.name("a/b"))
        assertEquals("a", Folders.name("a"))
    }

    @Test fun join() {
        assertEquals("a/b", Folders.join("a", "b"))
        assertEquals("b", Folders.join("", "b"))
        assertEquals("a", Folders.join("a", " "))
    }

    @Test fun within() {
        assertTrue(Folders.within("a/b", "a"))
        assertTrue(Folders.within("a", "a"))
        assertTrue(Folders.within("x", ""))
        assertFalse(Folders.within("ab", "a"))
        assertFalse(Folders.within("a", "a/b"))
    }

    @Test fun allAddsAncestorsSortsAndDedups() {
        assertEquals(listOf("a", "a/b", "École", "z"), Folders.all(listOf("z", "a/b", "", "a", "École")))
    }

    @Test fun children() {
        val all = Folders.all(listOf("a/b", "a/c", "d"))
        assertEquals(listOf("a", "d"), Folders.children(all, ""))
        assertEquals(listOf("a/b", "a/c"), Folders.children(all, "a"))
    }

    @Test fun moved() {
        assertEquals("x", Folders.moved("a", "a", "x"))
        assertEquals("x/b", Folders.moved("a/b", "a", "x"))
        assertEquals("p/q/b/c", Folders.moved("a/b/c", "a", "p/q"))
        assertEquals("ab", Folders.moved("ab", "a", "x"))
        assertEquals("b", Folders.moved("a/b", "a", ""))
    }
}
