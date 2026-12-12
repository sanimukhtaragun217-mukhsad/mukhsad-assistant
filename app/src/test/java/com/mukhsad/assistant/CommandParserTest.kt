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
    }
}
