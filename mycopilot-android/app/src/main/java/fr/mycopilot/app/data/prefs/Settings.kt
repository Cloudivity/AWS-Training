package fr.mycopilot.app.data.prefs

import android.content.Context
import fr.mycopilot.app.data.db.DayContext
import fr.mycopilot.app.domain.DayDefaults
import fr.mycopilot.app.focus.FocusConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.time.DayOfWeek

/** UX-01 : l'utilisateur choisit les modules affichés. */
enum class Module(val label: String, val description: String) {
    PROJETS("Projets SI", "Fiches projet, décisions, blocages, portefeuille."),
    FOCUS("Focus / Pomodoro", "Minuteur, capture des distractions, bilan."),
    VIDEOTHEQUE("Vidéothèque", "Formations, plateformes intégrées, notes horodatées."),
    NEUROCOMPASS("NeuroCompass", "Check-in, modes adaptatifs, habitudes."),
    SELFCONTROL("SelfControl", "STOP, calme, journal, coach vocal."),
    FLOTTANTS("Messages flottants", "Rappels contextuels discrets."),
    SANTE("Santé", "Carnet de suivi, rendez-vous, traitements confirmés."),
    FOYER("Foyer", "Listes, démarches, dépenses."),
}

data class AppSettings(
    val onboardingDone: Boolean = false,
    val modules: Set<Module> = Module.entries.toSet(),
    val week: Map<DayOfWeek, DayContext> = DayDefaults.DEFAULT_WEEK,
    val dayStartMin: Int = 8 * 60,
    val dayEndMin: Int = 18 * 60,
    val quietStartMin: Int = 21 * 60 + 30,
    val quietEndMin: Int = 7 * 60,
    val maxNotificationsPerDay: Int = 10,
    val fatigueThreshold: Int = 8,
    val lockSensitive: Boolean = true,
    val vaultRequireUnlock: Boolean = true,
    val vaultTimeoutMin: Int = 5,
    val floatingEnabled: Boolean = true,
    val floatingMaxPerDay: Int = 5,
    val floatingMinGapMin: Int = 45,
    val floatingDurationSec: Int = 10,
    val floatingTop: Boolean = true,
    val floatingTextSp: Int = 18,
    val floatingVibrate: Boolean = false,
    val pauseUntil: Long = 0,
    val confidentialPro: Boolean = false,
    val aiLocalEnabled: Boolean = true,
    val voiceEnabled: Boolean = true,
    val focusMin: Int = 25,
    val shortBreakMin: Int = 5,
    val longBreakMin: Int = 20,
    val cycles: Int = 4,
    val autoStartNext: Boolean = false,
    val focusVibrate: Boolean = true,
    val focusSound: Boolean = false,
    val historyRetentionDays: Int = 180,
    val theme: String = "SYSTEME",
    /** Moment soucis : relire chaque jour, à heure fixe, les soucis posés dans le vide-tête. */
    val worryEnabled: Boolean = true,
    val worryMin: Int = 18 * 60,
    val worryDurationMin: Int = 15,
    /** Invitation du soir à vider sa tête avant de clore la journée. */
    val eveningDumpEnabled: Boolean = true,
    val eveningDumpMin: Int = 20 * 60 + 30,
    /** Agendas du téléphone (Google, Outlook…) affichés en lecture seule ; ensemble vide = tous. */
    val deviceCalendarEnabled: Boolean = false,
    val deviceCalendars: Set<Long> = emptySet(),
    /** Mode brouillard : l'application s'ouvre sur « une chose à la fois ». */
    val fogMode: Boolean = false,
    /** Proposer le mode brouillard quand la concentration du check-in est basse. */
    val fogSuggest: Boolean = true,
    /** Lire les suggestions du mode brouillard à voix haute (jamais en mode professionnel confidentiel). */
    val fogSpeak: Boolean = false,
    /** Notification « Comment c'était ? » après une activité ou une tâche pariée. */
    val experienceAsk: Boolean = true,
) {
    fun focusConfig(): FocusConfig = FocusConfig(
        focusMin = focusMin, shortBreakMin = shortBreakMin, longBreakMin = longBreakMin,
        cyclesBeforeLong = 4, totalCycles = cycles, autoStartNext = autoStartNext,
        vibrate = focusVibrate, sound = focusSound,
    )

    fun isPaused(now: Long = System.currentTimeMillis()) = pauseUntil > now

    fun inQuietHours(minuteOfDay: Int): Boolean =
        if (quietStartMin <= quietEndMin) minuteOfDay in quietStartMin until quietEndMin
        else minuteOfDay >= quietStartMin || minuteOfDay < quietEndMin

    fun has(m: Module) = m in modules
}

/** Paramètres locaux (aucun compte requis, SEC-01). */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<AppSettings> = _state.asStateFlow()
    val value: AppSettings get() = _state.value

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_state.value)
        prefs.edit().putString("json", toJson(next)).apply()
        _state.value = next
    }

    fun reset() {
        prefs.edit().clear().apply()
        _state.value = AppSettings()
    }

    /** Paramètres sérialisés, pour la sauvegarde chiffrée. */
    fun exportJson(): String = toJson(_state.value)

    /** Restauration : les clés inconnues sont ignorées, les absentes gardent leur valeur par défaut. */
    fun importJson(json: String) = update { fromJson(json) }

    private fun read(): AppSettings = prefs.getString("json", null)?.let { runCatching { fromJson(it) }.getOrNull() } ?: AppSettings()

    private fun toJson(s: AppSettings): String = JSONObject().apply {
        put("onboardingDone", s.onboardingDone)
        put("modules", s.modules.joinToString(",") { it.name })
        put("week", DayDefaults.encode(s.week))
        put("dayStartMin", s.dayStartMin); put("dayEndMin", s.dayEndMin)
        put("quietStartMin", s.quietStartMin); put("quietEndMin", s.quietEndMin)
        put("maxNotificationsPerDay", s.maxNotificationsPerDay)
        put("fatigueThreshold", s.fatigueThreshold)
        put("lockSensitive", s.lockSensitive)
        put("vaultRequireUnlock", s.vaultRequireUnlock); put("vaultTimeoutMin", s.vaultTimeoutMin)
        put("floatingEnabled", s.floatingEnabled); put("floatingMaxPerDay", s.floatingMaxPerDay)
        put("floatingMinGapMin", s.floatingMinGapMin); put("floatingDurationSec", s.floatingDurationSec)
        put("floatingTop", s.floatingTop); put("floatingTextSp", s.floatingTextSp); put("floatingVibrate", s.floatingVibrate)
        put("pauseUntil", s.pauseUntil); put("confidentialPro", s.confidentialPro)
        put("aiLocalEnabled", s.aiLocalEnabled); put("voiceEnabled", s.voiceEnabled)
        put("focusMin", s.focusMin); put("shortBreakMin", s.shortBreakMin); put("longBreakMin", s.longBreakMin)
        put("cycles", s.cycles); put("autoStartNext", s.autoStartNext)
        put("focusVibrate", s.focusVibrate); put("focusSound", s.focusSound)
        put("historyRetentionDays", s.historyRetentionDays); put("theme", s.theme)
        put("worryEnabled", s.worryEnabled); put("worryMin", s.worryMin); put("worryDurationMin", s.worryDurationMin)
        put("eveningDumpEnabled", s.eveningDumpEnabled); put("eveningDumpMin", s.eveningDumpMin)
        put("deviceCalendarEnabled", s.deviceCalendarEnabled); put("deviceCalendars", s.deviceCalendars.joinToString(","))
        put("fogMode", s.fogMode); put("fogSuggest", s.fogSuggest); put("fogSpeak", s.fogSpeak); put("experienceAsk", s.experienceAsk)
    }.toString()

    private fun fromJson(json: String): AppSettings {
        val o = JSONObject(json)
        val d = AppSettings()
        return AppSettings(
            onboardingDone = o.optBoolean("onboardingDone", d.onboardingDone),
            modules = o.optString("modules", "").split(',').mapNotNull { n -> Module.entries.firstOrNull { it.name == n } }.toSet()
                .ifEmpty { if (o.has("modules")) emptySet() else d.modules },
            week = DayDefaults.decode(o.optString("week", "")),
            dayStartMin = o.optInt("dayStartMin", d.dayStartMin), dayEndMin = o.optInt("dayEndMin", d.dayEndMin),
            quietStartMin = o.optInt("quietStartMin", d.quietStartMin), quietEndMin = o.optInt("quietEndMin", d.quietEndMin),
            maxNotificationsPerDay = o.optInt("maxNotificationsPerDay", d.maxNotificationsPerDay),
            fatigueThreshold = o.optInt("fatigueThreshold", d.fatigueThreshold),
            lockSensitive = o.optBoolean("lockSensitive", d.lockSensitive),
            vaultRequireUnlock = o.optBoolean("vaultRequireUnlock", d.vaultRequireUnlock),
            vaultTimeoutMin = o.optInt("vaultTimeoutMin", d.vaultTimeoutMin),
            floatingEnabled = o.optBoolean("floatingEnabled", d.floatingEnabled),
            floatingMaxPerDay = o.optInt("floatingMaxPerDay", d.floatingMaxPerDay),
            floatingMinGapMin = o.optInt("floatingMinGapMin", d.floatingMinGapMin),
            floatingDurationSec = o.optInt("floatingDurationSec", d.floatingDurationSec),
            floatingTop = o.optBoolean("floatingTop", d.floatingTop),
            floatingTextSp = o.optInt("floatingTextSp", d.floatingTextSp),
            floatingVibrate = o.optBoolean("floatingVibrate", d.floatingVibrate),
            pauseUntil = o.optLong("pauseUntil", d.pauseUntil),
            confidentialPro = o.optBoolean("confidentialPro", d.confidentialPro),
            aiLocalEnabled = o.optBoolean("aiLocalEnabled", d.aiLocalEnabled),
            voiceEnabled = o.optBoolean("voiceEnabled", d.voiceEnabled),
            focusMin = o.optInt("focusMin", d.focusMin), shortBreakMin = o.optInt("shortBreakMin", d.shortBreakMin),
            longBreakMin = o.optInt("longBreakMin", d.longBreakMin), cycles = o.optInt("cycles", d.cycles),
            autoStartNext = o.optBoolean("autoStartNext", d.autoStartNext),
            focusVibrate = o.optBoolean("focusVibrate", d.focusVibrate), focusSound = o.optBoolean("focusSound", d.focusSound),
            historyRetentionDays = o.optInt("historyRetentionDays", d.historyRetentionDays),
            theme = o.optString("theme", d.theme),
            worryEnabled = o.optBoolean("worryEnabled", d.worryEnabled),
            worryMin = o.optInt("worryMin", d.worryMin),
            worryDurationMin = o.optInt("worryDurationMin", d.worryDurationMin),
            eveningDumpEnabled = o.optBoolean("eveningDumpEnabled", d.eveningDumpEnabled),
            eveningDumpMin = o.optInt("eveningDumpMin", d.eveningDumpMin),
            deviceCalendarEnabled = o.optBoolean("deviceCalendarEnabled", d.deviceCalendarEnabled),
            deviceCalendars = o.optString("deviceCalendars", "").split(',').mapNotNull { it.trim().toLongOrNull() }.toSet(),
            fogMode = o.optBoolean("fogMode", d.fogMode),
            fogSuggest = o.optBoolean("fogSuggest", d.fogSuggest),
            fogSpeak = o.optBoolean("fogSpeak", d.fogSpeak),
            experienceAsk = o.optBoolean("experienceAsk", d.experienceAsk),
        )
    }
}
