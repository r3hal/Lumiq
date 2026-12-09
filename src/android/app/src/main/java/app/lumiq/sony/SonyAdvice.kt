package app.lumiq.sony

import app.lumiq.aishot.AdviceSetting
import app.lumiq.aishot.SettingChange
import app.lumiq.aishot.SettingsAdviceLogic
import app.lumiq.aishot.SettingsContext
import app.lumiq.aishot.ShotIntent

object SonyAdvice {
    fun setting(a: AdviceSetting): SonyRemoteSetting = when (a) {
        AdviceSetting.Iso -> SonyRemoteSetting.Iso
        AdviceSetting.Aperture -> SonyRemoteSetting.Aperture
        AdviceSetting.Shutter -> SonyRemoteSetting.Shutter
        AdviceSetting.WhiteBalance -> SonyRemoteSetting.WhiteBalance
        AdviceSetting.Compensation -> SonyRemoteSetting.Compensation
    }

    fun token(value: SonySettingValue): String? = when (value) {
        is SonySettingValue.Text -> value.value.takeIf { it.isNotBlank() }
        is SonySettingValue.WhiteBalance -> value.mode.takeIf { value.temperature == null }
        is SonySettingValue.Compensation -> SonySettingValue.ev(value.index, value.step)?.let { SettingsAdviceLogic.evToken(it) }
    }

    private fun currentToken(value: SonySettingValue?): String? = when (value) {
        null -> null
        is SonySettingValue.WhiteBalance -> value.mode
        else -> token(value)
    }

    fun context(remote: SonyRemoteSnapshot, pending: Set<SonyRemoteSetting>, intent: ShotIntent): SettingsContext? {
        val options = LinkedHashMap<AdviceSetting, List<String>>()
        val current = HashMap<AdviceSetting, String>()
        val locked = HashSet<AdviceSetting>()
        for (a in AdviceSetting.entries) {
            val s = setting(a)
            val state = remote.settings[s]
            currentToken(state?.current)?.let { current[a] = it }
            when (remote.status(s, pending = s in pending)) {
                SonyRemoteControlStatus.Available -> {
                    val values = state?.choices.orEmpty().mapNotNull { token(it) }.distinct()
                    if (values.isNotEmpty()) options[a] = values
                }
                is SonyRemoteControlStatus.TemporarilyUnavailable -> if (a != AdviceSetting.WhiteBalance) locked += a
                else -> Unit
            }
        }
        if (options.isEmpty() && locked.isEmpty()) return null
        return SettingsContext(intent, remote.telemetry.mode, current, options, locked)
    }

    fun value(remote: SonyRemoteSnapshot, change: SettingChange): SonySettingValue? =
        remote.settings[setting(change.setting)]?.choices?.firstOrNull { token(it) == change.to }
}
