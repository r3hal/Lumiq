package app.lumiq

import app.lumiq.aishot.AIShotLogic
import app.lumiq.aishot.AIShotRequest
import app.lumiq.aishot.AdviceSetting
import app.lumiq.aishot.SettingsAdviceLogic
import app.lumiq.aishot.SettingsContext
import app.lumiq.aishot.ShotIntent
import app.lumiq.sony.SonyAdvice
import app.lumiq.sony.SonyRemoteSetting
import app.lumiq.sony.SonyRemoteSettingState
import app.lumiq.sony.SonyRemoteSnapshot
import app.lumiq.sony.SonySettingValue
import app.lumiq.sony.SonyTelemetry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsAdviceTest {
    private val context = SettingsContext(
        intent = ShotIntent.Motion,
        mode = "Manual",
        current = mapOf(AdviceSetting.Iso to "100", AdviceSetting.Shutter to "1/60", AdviceSetting.Aperture to "4.0", AdviceSetting.Compensation to "+0.0"),
        options = linkedMapOf(
            AdviceSetting.Iso to listOf("AUTO", "100", "200", "400", "800", "1600"),
            AdviceSetting.Shutter to listOf("30\"", "1\"", "1/60", "1/250", "1/1000", "1/4000"),
            AdviceSetting.Aperture to listOf("2.8", "4.0", "5.6", "8.0"),
            AdviceSetting.Compensation to listOf("-1.0", "-0.7", "-0.3", "+0.0", "+0.3", "+0.7", "+1.0"),
            AdviceSetting.WhiteBalance to listOf("Auto WB", "Daylight", "Shade"),
        ),
    )

    @Test fun picksOnlyAllowedValuesAndSkipsUnchanged() {
        val root = JSONObject(
            """{"scene":"motion","settings":{"iso":"ISO 800","shutter":"1/1000s","aperture":"f/4","compensation":0.33,"white_balance":"Tungsten"},"mode":null,"why":"Freeze the runner"}""",
        )
        val advice = SettingsAdviceLogic.parse(root, context)!!
        val changes = advice.changes.associate { it.setting to it.to }
        assertEquals("800", changes[AdviceSetting.Iso])
        assertEquals("1/1000", changes[AdviceSetting.Shutter])
        assertEquals("+0.3", changes[AdviceSetting.Compensation])
        // f/4 is already set; "Tungsten" is not offered by this camera.
        assertNull(changes[AdviceSetting.Aperture])
        assertNull(changes[AdviceSetting.WhiteBalance])
        assertEquals("motion", advice.scene)
        assertEquals("Freeze the runner", advice.why)
        assertNull(advice.modeHint)
    }

    @Test fun neverInventsValues() {
        assertNull(SettingsAdviceLogic.match(AdviceSetting.Shutter, "1/8000", context.options.getValue(AdviceSetting.Shutter)))
        assertNull(SettingsAdviceLogic.match(AdviceSetting.Aperture, "f/1.4", context.options.getValue(AdviceSetting.Aperture)))
        assertNull(SettingsAdviceLogic.match(AdviceSetting.Compensation, "+3", context.options.getValue(AdviceSetting.Compensation)))
        assertEquals("30\"", SettingsAdviceLogic.match(AdviceSetting.Shutter, "30\"", context.options.getValue(AdviceSetting.Shutter)))
        assertEquals("AUTO", SettingsAdviceLogic.match(AdviceSetting.Iso, "auto", context.options.getValue(AdviceSetting.Iso)))
    }

    @Test fun modeHintOnlyWhenItChangesTheMode() {
        val program = context.copy(mode = "Program Auto", options = mapOf(AdviceSetting.Iso to listOf("100", "400")), locked = setOf(AdviceSetting.Shutter))
        val advice = SettingsAdviceLogic.parse(JSONObject("""{"scene":"motion","settings":{},"mode":"s","why":"x"}"""), program)!!
        assertEquals("S", advice.modeHint)
        val same = SettingsAdviceLogic.parse(JSONObject("""{"scene":"motion","settings":{},"mode":"M"}"""), context)!!
        assertNull(same.modeHint)
        assertTrue(same.isEmpty)
    }

    @Test fun noAdviceWhenTheModelLeftItOut() {
        assertNull(SettingsAdviceLogic.parse(JSONObject("""{"subject":"x"}"""), context))
    }

    @Test fun promptListsOnlyWritableValues() {
        val prompt = SettingsAdviceLogic.prompt(context.copy(locked = setOf(AdviceSetting.Aperture)))
        assertTrue(prompt.contains("\"1/1000\""))
        assertTrue(prompt.contains("shooting: ${ShotIntent.Motion.brief}"))
        assertTrue(!prompt.contains("cannot be changed")) // aperture is writable here, so not reported as locked
    }

    @Test fun modelAnswerCarriesAdvice() {
        val request = AIShotRequest(ByteArray(0), 1.5, 1.0, 1.0, 2.0, zoomsByHand = true, settings = context)
        val text = """{"subject":"cyclist","tip":"Pan with the rider","technique":"rule of thirds","box_2d":[100,100,900,900],"confidence":0.8,
            "scene":"motion","settings":{"shutter":"1/1000"},"mode":null,"why":"Freeze the wheels"}"""
        val suggestion = AIShotLogic.parseModelJson(text, request, "gemini")
        assertEquals("1/1000", suggestion.advice!!.changes.single().to)
        assertTrue(AIShotLogic.prompt(request).contains("Also recommend camera settings"))
        val phone = AIShotRequest(ByteArray(0), 0.75, 1.0, 1.0, 6.0)
        assertNull(AIShotLogic.parseModelJson(text, phone, "gemini").advice)
        assertTrue(!AIShotLogic.prompt(phone).contains("Also recommend camera settings"))
    }

    @Test fun sonyContextUsesTheCamerasCurrentChoices() {
        val iso = SonyRemoteSettingState(SonySettingValue.Text("100"), listOf(SonySettingValue.Text("100"), SonySettingValue.Text("800")))
        val wb = SonyRemoteSettingState(
            SonySettingValue.WhiteBalance("Auto WB", null),
            listOf(SonySettingValue.WhiteBalance("Auto WB", null), SonySettingValue.WhiteBalance("Color Temperature", 5500), SonySettingValue.WhiteBalance("Shade", null)),
        )
        val ev = SonyRemoteSettingState(SonySettingValue.Compensation(0, 1), (-3..3).map { SonySettingValue.Compensation(it, 1) })
        val remote = SonyRemoteSnapshot(
            methods = setOf("setIsoSpeedRate", "setWhiteBalance", "setExposureCompensation"),
            availabilityKnown = true,
            settings = mapOf(SonyRemoteSetting.Iso to iso, SonyRemoteSetting.WhiteBalance to wb, SonyRemoteSetting.Compensation to ev),
            telemetry = SonyTelemetry(mode = "Program Auto"),
        )
        val c = SonyAdvice.context(remote, emptySet(), ShotIntent.Portrait)!!
        assertEquals(listOf("100", "800"), c.options[AdviceSetting.Iso])
        assertEquals(listOf("Auto WB", "Shade"), c.options[AdviceSetting.WhiteBalance])
        assertEquals("+0.7", c.options.getValue(AdviceSetting.Compensation)[5])
        // The camera has no aperture or shutter setter in Program Auto: locked, so the AI can suggest the dial.
        assertTrue(AdviceSetting.Aperture in c.locked && AdviceSetting.Shutter in c.locked)
        assertEquals("Program Auto", c.mode)
        val change = SettingsAdviceLogic.parse(JSONObject("""{"settings":{"iso":"800","compensation":"+0.7"}}"""), c)!!.changes
        assertEquals(SonySettingValue.Text("800"), SonyAdvice.value(remote, change[0]))
        assertEquals(SonySettingValue.Compensation(2, 1), SonyAdvice.value(remote, change[1]))
        // A setting being written is not offered.
        assertNull(SonyAdvice.context(remote, setOf(SonyRemoteSetting.Iso), ShotIntent.Auto)!!.options[AdviceSetting.Iso])
    }

    @Test fun noContextWithoutControls() {
        assertNull(SonyAdvice.context(SonyRemoteSnapshot(), emptySet(), ShotIntent.Auto))
        assertNotNull(SettingsAdviceLogic.display(AdviceSetting.Shutter, "30\""))
        assertEquals("30 s", SettingsAdviceLogic.display(AdviceSetting.Shutter, "30\""))
        assertEquals("f/2.8", SettingsAdviceLogic.display(AdviceSetting.Aperture, "2.8"))
    }
}
