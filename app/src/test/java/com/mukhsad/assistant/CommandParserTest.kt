package com.mukhsad.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class CommandParserTest {
    private fun p(s: String) = CommandParser.parse(CommandParser.normalize(s))

    @Test fun phoneCommands() {
        assertEquals(Command.Flashlight(true), p("Kunna fitila"))
        assertEquals(Command.Call("yakubu"), p("Kira Yakubu"))
        assertEquals(Command.OpenApp("whatsapp"), p("Buɗe WhatsApp"))
        assertEquals(Command.Alarm(6, 30), p("Saita alarm 6:30"))
        assertEquals(Command.Timer(300), p("Set timer for 5 minutes"))
        assertEquals(Command.Volume(true), p("Ƙara sauti"))
        assertEquals(Command.Media("play"), p("Kunna waƙa"))
        assertEquals(Command.Navigate("kaduna"), p("Kai ni Kaduna"))
        assertEquals(Command.Message("yakubu"), p("Tura saƙo zuwa Yakubu"))
        assertEquals(Command.Camera, p("Open camera"))
        assertEquals(Command.Ask, p("Menene sunanka"))
        assertEquals(Command.Alarm(6, 30), p("set alarm six thirty"))
        assertEquals(Command.Timer(1500), p("set timer twenty five minutes"))
        assertEquals(Command.Notifications("email"), p("check my email"))
        assertEquals(Command.Language(null), p("change language"))
        assertEquals("", CommandParser.afterWake("hello muck sad"))
        assertEquals("", CommandParser.afterWake("hey muck sad"))
        assertEquals(Command.Sum("1000"), p("what is twenty five times forty"))
        assertEquals("2500 naira 6 30 0 8 0", CommandParser.digits("two thousand five hundred naira six thirty zero eight zero"))
        assertEquals(Command.Note("buy fuel"), p("take a note buy fuel"))
        assertEquals(Command.Home, p("go home"))
        assertEquals(Command.Home, p("go back to home screen"))
        assertEquals(Command.Media("pause"), p("stop the video"))
        assertEquals(Command.Stop, p("goodbye"))
        assertEquals(true, Knowledge.answer("give me business advice", false) != null)
        assertEquals(true, Knowledge.answer("tell me more", false) != null)
        assertEquals(null, Knowledge.answer("he dealt", false))
    }
}
