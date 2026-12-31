package com.fearmikey.parley.ime

import com.fearmikey.parley.ime.VoiceCommands.Action
import com.fearmikey.parley.ime.VoiceCommands.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandsTest {
    private fun p(s: String) = VoiceCommands.parse(s)

    /** [last] was said after a clear pause. */
    private fun p(s: String, last: String?) = VoiceCommands.parse(s, last)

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

    @Test fun newLineAfterAPause() {
        assertEquals(Result("Hello there", "\n"), p("Hello there new line", "New line."))
        assertEquals(Result("Hello there.", "\n"), p("Hello there. New line.", "New line"))
        // Whisper's pause comma before the command goes away.
        assertEquals(Result("Hello there", "\n"), p("Hello there, new line.", "new line"))
        assertEquals(Result("Dear Sam", "\n\n"), p("Dear Sam, new paragraph.", "New paragraph."))
        assertEquals(Result("List", "\n\n"), p("List new line, new line.", "New line."))
        assertEquals(Result("List", "\n\n"), p("List new line, new line.", "New line, new line."))
    }

    @Test fun commandsInOneBreathAreText() {
        for (s in listOf(
            "Please do not delete that.", "I did not want to delete that.", "The Victorian period.", "A very busy period",
            "A long comma.", "We are on a new line.", "Hello there new line", "I hate this, scratch that.", "How are you, question mark?",
        )) assertEquals(s, Result(s), p(s, null))
    }

    @Test fun theLastPartMustBeTheCommandItself() {
        assertEquals(Result("The Victorian period."), p("The Victorian period.", "Victorian period."))
        assertEquals(Result("We are on a new line."), p("We are on a new line.", "on a new line"))
        // The server heard the part differently on its own: typed as said.
        assertEquals(Result("Hello there. Period."), p("Hello there. Period.", "Kameh."))
        assertEquals(Result("Hello there. Period."), p("Hello there. Period.", ""))
    }

    @Test fun knowsWhenTheLastPartMatters() {
        for (s in listOf("Hello there. New line.", "Please do not delete that.", "The Victorian period")) assertTrue(s, VoiceCommands.mayEndWithCommand(s))
        for (s in listOf("Hello there.", "New line.", "Period", "Please send.", "")) assertFalse(s, VoiceCommands.mayEndWithCommand(s))
    }

    @Test fun newLineInTheMiddleIsText() {
        assertEquals(Result("Draw a new line here."), p("Draw a new line here."))
        assertEquals(Result("The newline character."), p("The newline character."))
    }

    @Test fun punctuationWordsAfterAPause() {
        assertEquals(Result("Hello."), p("Hello period", "Period."))
        assertEquals(Result("Hello,"), p("Hello, comma.", "Comma"))
        assertEquals(Result("How are you?"), p("How are you? Question mark.", "Question mark?"))
        assertEquals(Result("How are you?"), p("How are you, question mark?", "Question mark."))
        assertEquals(Result("Wow!"), p("Wow. Exclamation mark!", "Exclamation mark!"))
        assertEquals(Result("Done."), p("Done full stop.", "Full stop."))
        // Whisper's echo of a lone word.
        assertEquals(Result("Hello there."), p("Hello there. Period. Period.", "Period."))
    }

    @Test fun punctuationWordsAlone() {
        assertEquals(Result("."), p("Period."))
        assertEquals(Result(","), p("Comma."))
        assertEquals(Result("?"), p("Question mark?"))
        assertEquals(Result("!"), p("Exclamation point!"))
    }

    @Test fun punctuationThenNewLine() {
        assertEquals(Result(",", "\n"), p("Comma, new line."))
        assertEquals(Result("Hello,", "\n"), p("Hello comma new line", "Comma, new line."))
        assertEquals(Result("Thanks!", "\n\n"), p("Thanks exclamation point. New paragraph.", "Exclamation point. New paragraph."))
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

    @Test fun deleteThatAfterAPauseDropsTheUtterance() {
        assertEquals(Result(""), p("I hate this, scratch that.", "Scratch that."))
        assertEquals(Result(""), p("Meet at five. Delete that.", "Delete that."))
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
        // Never together with a sentence, not even after a pause.
        assertEquals(Result("See you there. Send."), p("See you there. Send.", "Send."))
        assertEquals(Result("Did you send message?"), p("Did you send message?"))
    }

    @Test fun otherLanguagesAndDigitsAreLeftAlone() {
        assertEquals(Result("Send 5"), p("Send 5"))
        assertEquals(Result("Neue Zeile."), p("Neue Zeile."))
        assertEquals(Result("Café période."), p("Café période."))
    }
}
