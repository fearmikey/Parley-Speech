package com.fearmikey.parley.ime

import com.fearmikey.parley.ime.VoiceCommands.Action
import com.fearmikey.parley.ime.VoiceCommands.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandsTest {
    private fun p(s: String) = VoiceCommands.parse(s)

    @Test fun plainTextPassesThrough() {
        assertEquals(Result("Hello there."), p(" Hello there. "))
        assertEquals(Result(""), p(""))
        assertEquals(Result("..."), p("..."))
    }

    @Test fun newLineAloneWithWhisperPunctuation() {
        for (s in listOf("new line", "New line.", "New line!", "Newline.", "New-line.", "new, line.")) {
            assertEquals(s, Result("", "\n"), p(s))
        }
        assertEquals(Result("", "\n\n"), p("New paragraph."))
    }

    @Test fun newLineAtTheEnd() {
        assertEquals(Result("Hello there", "\n"), p("Hello there new line"))
        assertEquals(Result("Hello there.", "\n"), p("Hello there. New line."))
        // Whisper's pause comma before the command goes away.
        assertEquals(Result("Hello there", "\n"), p("Hello there, new line."))
        assertEquals(Result("Dear Sam", "\n\n"), p("Dear Sam, new paragraph."))
        assertEquals(Result("List", "\n\n"), p("List new line, new line."))
    }

    @Test fun newLineInTheMiddleIsText() {
        assertEquals(Result("Draw a new line here."), p("Draw a new line here."))
        assertEquals(Result("The newline character."), p("The newline character."))
    }

    @Test fun punctuationWordsAtTheEnd() {
        assertEquals(Result("Hello."), p("Hello period"))
        assertEquals(Result("Hello."), p("Hello period."))
        assertEquals(Result("Hello,"), p("Hello comma"))
        assertEquals(Result("Hello,"), p("Hello, comma."))
        assertEquals(Result("How are you?"), p("How are you question mark"))
        assertEquals(Result("How are you?"), p("How are you? Question mark."))
        assertEquals(Result("How are you?"), p("How are you, question mark?"))
        assertEquals(Result("Wow!"), p("Wow exclamation point."))
        assertEquals(Result("Wow!"), p("Wow. Exclamation mark!"))
        assertEquals(Result("Done."), p("Done full stop."))
    }

    @Test fun punctuationWordsAlone() {
        assertEquals(Result("."), p("Period."))
        assertEquals(Result(","), p("Comma."))
        assertEquals(Result("?"), p("Question mark?"))
        assertEquals(Result("!"), p("Exclamation point!"))
    }

    @Test fun knowsWhenTheUserNamedTheMark() {
        assertTrue(VoiceCommands.endsWithMark("Hello period."))
        assertTrue(VoiceCommands.endsWithMark("Question mark?"))
        assertFalse(VoiceCommands.endsWithMark("Hello."))
    }

    @Test fun punctuationThenNewLine() {
        assertEquals(Result("Hello,", "\n"), p("Hello comma new line"))
        assertEquals(Result("Thanks!", "\n\n"), p("Thanks exclamation point. New paragraph."))
    }

    @Test fun punctuationInTheMiddleIsText() {
        assertEquals(Result("The trial period ends today."), p("The trial period ends today."))
        assertEquals(Result("Put a comma here please."), p("Put a comma here please."))
    }

    @Test fun deleteThatAlone() {
        for (s in listOf("Delete that.", "delete that", "Scratch that!", "Undo.", "Undo that.", "Delete, that.")) {
            assertEquals(s, Result("", "", Action.DELETE_PREVIOUS), p(s))
        }
    }

    @Test fun deleteThatAtTheEndDropsTheUtterance() {
        assertEquals(Result(""), p("I hate this, scratch that."))
        assertEquals(Result(""), p("Meet at five. Delete that."))
    }

    @Test fun undoOnlyWorksAlone() {
        assertEquals(Result("You can't undo."), p("You can't undo."))
        assertEquals(Result("Delete that file now."), p("Delete that file now."))
    }

    @Test fun sendOnlyWorksAlone() {
        for (s in listOf("Send.", "send", "Send message.", "Send the message!", "SEND")) {
            assertEquals(s, Result("", "", Action.SEND), p(s))
        }
        assertEquals(Result("I will send it."), p("I will send it."))
        assertEquals(Result("Please send."), p("Please send."))
        assertEquals(Result("Did you send message?"), p("Did you send message?"))
    }

    @Test fun otherLanguagesAndDigitsAreLeftAlone() {
        assertEquals(Result("Send 5"), p("Send 5"))
        assertEquals(Result("Neue Zeile."), p("Neue Zeile."))
        assertEquals(Result("Café période."), p("Café période."))
    }
}
