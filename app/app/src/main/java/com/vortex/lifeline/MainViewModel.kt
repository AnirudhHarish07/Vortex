package com.vortex.lifeline

import android.app.Application
import android.content.Context
import android.location.Location
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vortex.lifeline.data.AppDatabase
import com.vortex.lifeline.data.CachedAlert
import com.vortex.lifeline.data.Hazard
import com.vortex.lifeline.data.Place
import com.vortex.lifeline.data.PlaceType
import com.vortex.lifeline.data.Profile
import com.vortex.lifeline.data.Reminder
import com.vortex.lifeline.net.Api
import com.vortex.lifeline.net.ApiException
import com.vortex.lifeline.net.CloudSession
import com.vortex.lifeline.net.MapDataRepository
import com.vortex.lifeline.net.SyncRepository
import com.vortex.lifeline.net.SyncResult
import com.vortex.lifeline.net.syncedFieldsDiffer
import com.vortex.lifeline.util.BoxEvent
import com.vortex.lifeline.util.BoxLink
import com.vortex.lifeline.util.BoxState
import com.vortex.lifeline.util.BoxStatus
import com.vortex.lifeline.util.PairResult
import com.vortex.lifeline.util.Geo
import com.vortex.lifeline.util.LocationProvider
import com.vortex.lifeline.util.Notify
import com.vortex.lifeline.util.PowerOutage
import com.vortex.lifeline.util.Reminders
import com.vortex.lifeline.util.Route
import com.vortex.lifeline.util.Routing
import com.vortex.lifeline.util.Signal
import com.vortex.lifeline.util.SignalMonitor
import com.vortex.lifeline.util.SosManager
import com.vortex.lifeline.util.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.IOException
import kotlin.math.roundToInt

enum class FixSource { LIVE, SAVED, DEFAULT }

data class Fix(val lat: Double, val lon: Double, val accuracy: Float?, val source: FixSource) {
    val live get() = source == FixSource.LIVE
}

enum class LoginStep { IDLE, BUSY, NEW_PASSWORD }

data class CloudUi(
    val signedIn: Boolean,
    val boxId: String,
    val baseUrl: String,
    val lastSync: Long,
    val syncing: Boolean = false,
    val step: LoginStep = LoginStep.IDLE,
    val error: String? = null,
)

enum class SyncPhase { IDLE, PAIRING, CONNECTING, CONNECTED, FAILED }

/** Progress of the "Sync with box" button on the dashboard. */
data class BoxSync(val phase: SyncPhase = SyncPhase.IDLE, val message: String = "")

data class NearbyPlace(val place: Place, val distanceKm: Double, val bearing: Double)

/** A hazard zone that covers the user's current position, or the box's. */
data class AreaWarning(val hazard: Hazard, val atBox: Boolean)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val db = AppDatabase.get(app)
    private val prefs = app.getSharedPreferences("lifeline", Context.MODE_PRIVATE)
    private val locationProvider = LocationProvider(app)
    private val sos = SosManager(app, db)
    private val mapData = MapDataRepository(app, db)

    /** Localized text for messages produced here. */
    private fun t(@StringRes id: Int, vararg args: Any) = getApplication<Application>().tr(id, *args)

    val profile: StateFlow<Profile?> = db.profileDao().observe()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * null while the database is still loading, true until the patient details have been saved once,
     * false from then on. The details are asked for exactly one time; after that they can only be edited.
     */
    val needsOnboarding: StateFlow<Boolean?> = db.profileDao().observe()
        .map<Profile?, Boolean?> { it == null || it.name.isBlank() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val signal: StateFlow<Signal> = SignalMonitor.updates(app)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Signal.UNKNOWN)

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()
    private fun say(text: String) { _messages.tryEmit(text) }

    private val _shake = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val shake: SharedFlow<Unit> = _shake.asSharedFlow()
    fun onShake() { _shake.tryEmit(Unit) }

    // ---- Device location -------------------------------------------------------------------

    // Chennai city centre, only used if there has never been a GPS fix.
    private val default = Fix(13.0475, 80.2090, null, FixSource.DEFAULT)

    private val _fix = MutableStateFlow(loadSavedFix())
    val fix: StateFlow<Fix> = _fix.asStateFlow()

    private fun loadSavedFix(): Fix {
        val lat = prefs.getString("lat", null)?.toDoubleOrNull()
        val lon = prefs.getString("lon", null)?.toDoubleOrNull()
        return if (lat != null && lon != null) Fix(lat, lon, null, FixSource.SAVED) else default
    }

    private var locationJob: Job? = null

    /** Call once ACCESS_FINE_LOCATION (or coarse) has been granted. */
    fun startLocation() {
        if (locationJob?.isActive == true) return
        locationJob = viewModelScope.launch {
            locationProvider.updates().collect { loc: Location ->
                _fix.value = Fix(loc.latitude, loc.longitude, if (loc.hasAccuracy()) loc.accuracy else null, FixSource.LIVE)
                prefs.edit().putString("lat", loc.latitude.toString()).putString("lon", loc.longitude.toString()).apply()
            }
        }
    }

    // ---- Nearby places ---------------------------------------------------------------------

    val types = MutableStateFlow(PlaceType.entries.toSet())
    val radiusKm = MutableStateFlow(5f)

    private suspend fun query(fix: Fix, types: Set<PlaceType>, radius: Double): List<NearbyPlace> {
        val b = Geo.box(fix.lat, fix.lon, radius)
        return db.placeDao().inBox(b[0], b[1], b[2], b[3])
            .filter { it.placeType in types }
            .map { NearbyPlace(it, Geo.distanceKm(fix.lat, fix.lon, it.lat, it.lon), Geo.bearing(fix.lat, fix.lon, it.lat, it.lon)) }
            .filter { it.distanceKm <= radius }
            .sortedBy { it.distanceKm }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val nearby: StateFlow<List<NearbyPlace>> = combine(fix, types, radiusKm) { f, t, r -> Triple(f, t, r) }
        .flatMapLatest { (f, t, r) -> flow { emit(
            // Nearest few of EACH kind, so a crowd of clinics can never hide the fire station or the NGO.
            query(f, t, r.toDouble()).groupBy { it.place.placeType }
                .flatMap { (_, list) -> list.take(MAX_PER_TYPE) }
                .sortedBy { it.distanceKm },
        ) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Closest place of each kind within 25 km, ignoring the map filters (shown on the Me tab). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val nearestOfEach: StateFlow<List<NearbyPlace>> = fix
        .flatMapLatest { f ->
            flow {
                val all = query(f, PlaceType.entries.toSet(), 25.0)
                emit(PlaceType.entries.mapNotNull { type -> all.firstOrNull { it.place.placeType == type } })
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ---- Hazard zones ----------------------------------------------------------------------

    val hazards: StateFlow<List<Hazard>> = db.hazardDao().observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun inside(h: Hazard, lat: Double, lon: Double) = Geo.distanceKm(lat, lon, h.lat, h.lon) * 1000 <= h.radiusM

    val warnings: StateFlow<List<AreaWarning>> = combine(fix, profile, hazards) { f, p, list ->
        list.flatMap { h ->
            buildList {
                if (f.source != FixSource.DEFAULT && inside(h, f.lat, f.lon)) add(AreaWarning(h, atBox = false))
                val bl = p?.boxLat
                val bo = p?.boxLon
                if (bl != null && bo != null && inside(h, bl, bo)) add(AreaWarning(h, atBox = true))
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ---- Walking route ---------------------------------------------------------------------

    private val _route = MutableStateFlow<Route?>(null)
    val route: StateFlow<Route?> = _route.asStateFlow()
    private val _routing = MutableStateFlow(false)
    val routing: StateFlow<Boolean> = _routing.asStateFlow()

    fun showRoute(n: NearbyPlace) {
        if (_routing.value) return
        viewModelScope.launch {
            _routing.value = true
            val f = fix.value
            val fresh = Routing.fetch(getApplication(), f.lat, f.lon, n.place.lat, n.place.lon, n.place.name)
            _routing.value = false
            if (fresh != null) { _route.value = fresh; return@launch }
            val saved = Routing.cached(getApplication(), n.place.lat, n.place.lon)
            _route.value = saved
            say(t(if (saved != null) R.string.route_cached else R.string.route_unavailable))
        }
    }

    fun clearRoute() { _route.value = null }

    // ---- Profile and box -------------------------------------------------------------------

    fun saveProfile(p: Profile) = viewModelScope.launch(Dispatchers.IO) {
        val old = db.profileDao().get()
        // Edits to synced fields are marked for upload, but only once signed in.
        val dirty = old?.dirty == true || (session.signedIn && (old == null || p.syncedFieldsDiffer(old)))
        db.profileDao().save(p.copy(id = 1, dirty = dirty, serverUpdatedAt = old?.serverUpdatedAt ?: ""))
        // New dialysis date or backup hours: refresh the local alarms.
        Reminders.rescheduleAll(getApplication())
        say(t(R.string.msg_saved))
        if (dirty && session.signedIn) syncNow(showOk = false)
    }

    fun setBoxHere() {
        val f = fix.value
        if (!f.live) { say(t(R.string.msg_wait_gps)); return }
        saveProfile((profile.value ?: Profile()).copy(boxLat = f.lat, boxLon = f.lon))
    }

    // ---- Power outage countdown and reminders ----------------------------------------------

    private val _outageStart = MutableStateFlow(PowerOutage.startedAt(app))
    /** Epoch millis when the user reported a power cut, or 0 when the power is on. */
    val outageStart: StateFlow<Long> = _outageStart.asStateFlow()

    fun startOutage() {
        val hours = profile.value?.backupHours?.toDoubleOrNull()
        _outageStart.value = PowerOutage.start(getApplication(), hours)
        if (hours == null || hours <= 0) say(t(R.string.power_set_hours))
    }

    fun endOutage() {
        PowerOutage.stop(getApplication())
        _outageStart.value = 0L
    }

    val reminders: StateFlow<List<Reminder>> = db.reminderDao().observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addReminder(label: String, hour: Int, minute: Int) = viewModelScope.launch(Dispatchers.IO) {
        if (label.isBlank()) return@launch
        val id = db.reminderDao().insert(Reminder(label = label.trim(), hour = hour, minute = minute))
        Reminders.scheduleMed(getApplication(), id, label.trim(), hour, minute)
    }

    fun setReminderEnabled(r: Reminder, enabled: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        db.reminderDao().setEnabled(r.id, enabled)
        Reminders.scheduleMed(getApplication(), r.copy(enabled = enabled))
    }

    fun deleteReminder(r: Reminder) = viewModelScope.launch(Dispatchers.IO) {
        db.reminderDao().delete(r.id)
        Reminders.cancelMed(getApplication(), r.id)
    }

    // ---- SOS / check-in / share location ---------------------------------------------------

    private fun locationText(f: Fix): String {
        val link = "https://maps.google.com/?q=${f.lat},${f.lon}"
        return when (f.source) {
            FixSource.LIVE -> f.accuracy?.let { t(R.string.sms_loc_live, link, it.roundToInt()) } ?: t(R.string.sms_loc_live_noacc, link)
            FixSource.SAVED -> t(R.string.sms_loc_saved, link)
            FixSource.DEFAULT -> t(R.string.sms_loc_unknown)
        }
    }

    private fun who(p: Profile): String {
        val name = p.name.ifBlank { t(R.string.sms_default_name) }
        return if (p.boxId.isNotBlank()) t(R.string.sms_who_box, name, p.boxId) else name
    }

    private fun sendToContacts(text: (Profile, Fix) -> String) = viewModelScope.launch(Dispatchers.IO) {
        val p = profile.value ?: Profile()
        say(sos.sendToContacts(p, text(p, fix.value)))
    }

    fun sendSos() {
        sendSosSms()
        if (box.pairedBox() != null) sendBox(BoxEvent.EVACUATE)
    }

    private fun sendSosSms() = sendToContacts { p, f ->
        listOfNotNull(
            t(R.string.sms_sos, who(p), locationText(f)),
            p.bloodGroup.takeIf { it.isNotBlank() }?.let { t(R.string.sms_blood, it) },
            p.conditions.takeIf { it.isNotBlank() }?.let { t(R.string.sms_conditions, it) },
        ).joinToString(" ")
    }

    fun sendSafe() = sendToContacts { p, _ -> t(R.string.sms_safe, who(p)) }

    fun shareLocation() = sendToContacts { p, f -> t(R.string.sms_location, who(p), locationText(f)) }

    /** Fallback when the box could not be reached: text the same request to the contacts. */
    fun smsHelp(event: BoxEvent) = sendToContacts { p, f -> t(R.string.sms_help, who(p), t(event.labelRes), locationText(f)) }

    // ---- Cloud sync ------------------------------------------------------------------------

    private val session = CloudSession(app)
    private val repo = SyncRepository(app, db)

    private fun cloudState(step: LoginStep = LoginStep.IDLE, error: String? = null, syncing: Boolean = false) =
        CloudUi(session.signedIn, session.boxId, session.baseUrl, session.lastSync, syncing, step, error)

    private val _cloud = MutableStateFlow(cloudState())
    val cloud: StateFlow<CloudUi> = _cloud.asStateFlow()

    val alerts: StateFlow<List<CachedAlert>> = db.alertDao().observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var syncJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            mapData.seedIfEmpty()
            Reminders.rescheduleAll(getApplication())
            mapData.refresh()
        }
        MapDataRepository.schedule(app)
        if (session.signedIn) {
            SyncRepository.schedule(app)
            syncNow(showOk = false, showOffline = false)
        }
    }

    fun signIn(baseUrl: String, boxId: String, password: String) {
        if (boxId.isBlank() || password.isEmpty() || baseUrl.isBlank()) {
            _cloud.value = cloudState(error = t(R.string.cloud_fill_all)); return
        }
        viewModelScope.launch {
            _cloud.value = cloudState(LoginStep.BUSY)
            try {
                session.baseUrl = baseUrl
                val result = Api(session.baseUrl).login(boxId.trim(), password)
                session.boxId = boxId
                session.token = result.token
                if (result.mustChangePassword) _cloud.value = cloudState(LoginStep.NEW_PASSWORD) else finishSignIn()
            } catch (e: ApiException) {
                _cloud.value = cloudState(error = e.message)
            } catch (_: IOException) {
                _cloud.value = cloudState(error = t(R.string.cloud_unreachable))
            }
        }
    }

    /** First login with a temporary password: the server requires a new one (12 to 72 bytes). */
    fun setNewPassword(password: String) {
        if (password.toByteArray().size !in 12..72) {
            _cloud.value = cloudState(LoginStep.NEW_PASSWORD, t(R.string.cloud_pw_length)); return
        }
        viewModelScope.launch {
            _cloud.value = cloudState(LoginStep.BUSY)
            try {
                Api(session.baseUrl, session.token).patchHousehold(session.boxId, JSONObject().put("password", password))
                finishSignIn()
            } catch (e: ApiException) {
                _cloud.value = cloudState(LoginStep.NEW_PASSWORD, e.message)
            } catch (_: IOException) {
                _cloud.value = cloudState(LoginStep.NEW_PASSWORD, t(R.string.cloud_unreachable_short))
            }
        }
    }

    fun cancelSignIn() { session.signOut(); _cloud.value = cloudState() }

    private fun finishSignIn() {
        SyncRepository.schedule(getApplication())
        _cloud.value = cloudState()
        syncNow()
    }

    fun signOut() {
        session.signOut()
        SyncRepository.cancel(getApplication())
        _cloud.value = cloudState()
        say(t(R.string.cloud_signed_out))
    }

    fun syncNow(showOk: Boolean = true, showOffline: Boolean = true) {
        if (syncJob?.isActive == true) return
        if (!session.signedIn) { say(t(R.string.sync_signin)); return }
        syncJob = viewModelScope.launch {
            _cloud.value = cloudState(syncing = true)
            val result = repo.sync()
            // Hazards and help locations ride along with every sync.
            mapData.refresh()
            _cloud.value = cloudState()
            val show = when (result) {
                is SyncResult.Ok -> showOk
                is SyncResult.Offline -> showOffline
                else -> true
            }
            if (show) say(result.message)
        }
    }

    // ---- LifeLine box over Bluetooth -------------------------------------------------------

    private val box = BoxLink(app)
    private val _boxStatus = MutableStateFlow(box.status())
    val boxStatus: StateFlow<BoxStatus> = _boxStatus.asStateFlow()
    private val _boxBusy = MutableStateFlow(false)
    val boxBusy: StateFlow<Boolean> = _boxBusy.asStateFlow()
    private val _boxFailure = MutableStateFlow<BoxEvent?>(null)
    /** The last request the box never confirmed. Stays set until it is retried, dismissed or succeeds. */
    val boxFailure: StateFlow<BoxEvent?> = _boxFailure.asStateFlow()

    fun refreshBox() { _boxStatus.value = box.status() }

    private val _boxSync = MutableStateFlow(BoxSync())
    val boxSync: StateFlow<BoxSync> = _boxSync.asStateFlow()

    /** The request currently being sent to the box, and the one it just confirmed, for button feedback. */
    private val _boxSending = MutableStateFlow<BoxEvent?>(null)
    val boxSending: StateFlow<BoxEvent?> = _boxSending.asStateFlow()
    private val _boxSent = MutableStateFlow<BoxEvent?>(null)
    val boxSent: StateFlow<BoxEvent?> = _boxSent.asStateFlow()

    private fun syncFailed(text: String) { _boxSync.value = BoxSync(SyncPhase.FAILED, text); refreshBox() }

    /**
     * Finds the box, pairs with it if needed, and checks the link. The screen makes sure Bluetooth
     * is on and the permissions are granted before calling this.
     */
    fun syncBox() {
        val phase = _boxSync.value.phase
        if (phase == SyncPhase.PAIRING || phase == SyncPhase.CONNECTING) return
        viewModelScope.launch {
            var st = box.status()
            when (st.state) {
                BoxState.NO_BLUETOOTH -> return@launch syncFailed(t(R.string.box_no_bt))
                BoxState.NEED_PERMISSION -> return@launch syncFailed(t(R.string.box_need_permission))
                BoxState.BLUETOOTH_OFF -> return@launch syncFailed(t(R.string.box_bt_off))
                BoxState.NOT_PAIRED -> {
                    _boxSync.value = BoxSync(SyncPhase.PAIRING)
                    when (box.findAndPair()) {
                        PairResult.PAIRED -> {}
                        PairResult.NOT_FOUND -> return@launch syncFailed(t(R.string.box_fail_notfound))
                        PairResult.FAILED -> return@launch syncFailed(t(R.string.box_fail_pairing))
                    }
                    st = box.status()
                }
                BoxState.PAIRED -> {}
            }
            _boxSync.value = BoxSync(SyncPhase.CONNECTING)
            if (box.connectOnce()) {
                _boxSync.value = BoxSync(SyncPhase.CONNECTED, t(R.string.box_sync_ok, st.name.ifBlank { BoxLink.BOX_NAME }))
            } else {
                _boxSync.value = BoxSync(SyncPhase.FAILED, t(R.string.box_sync_fail_connect))
            }
            refreshBox()
        }
    }

    fun dismissBoxFailure() { _boxFailure.value = null }

    fun sendBox(event: BoxEvent) {
        if (_boxBusy.value) { say(t(R.string.box_busy)); return }
        viewModelScope.launch {
            _boxBusy.value = true
            _boxSending.value = event
            _boxSent.value = null
            val result = box.send(event)
            _boxBusy.value = false
            _boxSending.value = null
            say(result.message)
            if (result.ok) {
                _boxFailure.value = null
                _boxSent.value = event
                _boxSync.value = BoxSync(SyncPhase.CONNECTED, t(R.string.box_sync_ok, BoxLink.BOX_NAME))
                launch { delay(2_500); if (_boxSent.value == event) _boxSent.value = null }
            } else {
                _boxSync.value = BoxSync(SyncPhase.FAILED, result.message)
                _boxFailure.value = event
                // A request that silently did not arrive is dangerous, so make noise about it.
                Notify.show(
                    getApplication(), Notify.CH_ALERTS, Notify.BOX_FAILED_ID,
                    t(R.string.notif_box_failed_title), t(R.string.notif_box_failed_text, t(event.labelRes)), withCall = true,
                )
            }
            refreshBox()
        }
    }

    private companion object {
        const val MAX_PER_TYPE = 30
    }
}
