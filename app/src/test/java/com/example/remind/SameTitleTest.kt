package com.example.remind

import com.example.remind.data.sameTitle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SameTitleTest {
    @Test
    fun ignoresCaseSpacesAndPunctuation() {
        assertTrue(sameTitle("Agent ka core loop kaise kaam karta hai? (4 steps)", "agent ka core loop kaise kaam karta hai (4 steps)"))
    }

    @Test
    fun differentWordsDoNotMatch() {
        assertFalse(sameTitle("ReAct aur CoT mein farak?", "ReAct aur ToT mein farak?"))
    }

    @Test
    fun emptyTitlesNeverMatch() {
        assertFalse(sameTitle("???", "!!!"))
    }
}
