package com.example.smartdryingrack.feature.voice

import com.example.smartdryingrack.domain.model.LightingZone
import com.example.smartdryingrack.domain.model.RackMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceCommandsTest {
    private val all = LightingZone.entries.toSet()

    @Test fun rackMotion() {
        assertEquals(VoiceCommand.Retract, parseVoiceCommand("Retract the rack"))
        assertEquals(VoiceCommand.Retract, parseVoiceCommand("retrack"))
        assertEquals(VoiceCommand.Retract, parseVoiceCommand("bring in the clothes"))
        assertEquals(VoiceCommand.Extend, parseVoiceCommand("extend"))
        assertEquals(VoiceCommand.Extend, parseVoiceCommand("ilabas"))
    }

    @Test fun stopWinsOverEverything() {
        assertEquals(VoiceCommand.Stop, parseVoiceCommand("stop"))
        assertEquals(VoiceCommand.Stop, parseVoiceCommand("stop extending"))
        assertEquals(VoiceCommand.Stop, parseVoiceCommand("hinto"))
    }

    @Test fun lights() {
        assertEquals(VoiceCommand.Lights(all, true, null), parseVoiceCommand("open all lights"))
        assertEquals(VoiceCommand.Lights(setOf(LightingZone.FRONT), true, null), parseVoiceCommand("turn on the front light"))
        assertEquals(VoiceCommand.Lights(setOf(LightingZone.FRONT), true, null), parseVoiceCommand("open front light"))
        assertEquals(VoiceCommand.Lights(setOf(LightingZone.BALCONY), false, null), parseVoiceCommand("turn off balcony light"))
        assertEquals(VoiceCommand.Lights(setOf(LightingZone.BALCONY), true, 50), parseVoiceCommand("balcony light 50 percent"))
        assertEquals(VoiceCommand.Lights(all, false, null), parseVoiceCommand("patayin lahat ng ilaw"))
    }

    @Test fun modes() {
        assertEquals(VoiceCommand.Mode(RackMode.AUTO), parseVoiceCommand("auto mode"))
        assertEquals(VoiceCommand.Mode(RackMode.MANUAL), parseVoiceCommand("switch to manual"))
    }

    @Test fun ambiguousOrUnknownIsRejected() {
        assertNull(parseVoiceCommand("hello there"))
        assertNull(parseVoiceCommand("extend and retract"))
        assertNull(parseVoiceCommand("turn the lights on and off"))
    }

    @Test fun firstUnderstoodAlternativeWins() {
        assertEquals(VoiceCommand.Retract, parseVoiceAlternatives(listOf("we track", "retract")))
    }
}
