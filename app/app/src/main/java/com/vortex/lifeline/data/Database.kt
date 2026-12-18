package com.vortex.lifeline.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** Single-row table (id is always 1): the person the box belongs to. */
@Entity(tableName = "profile")
data class Profile(
    @PrimaryKey val id: Int = 1,
    val name: String = "",
    val age: String = "",
    val bloodGroup: String = "",
    val allergies: String = "",
    val conditions: String = "",
    val medications: String = "",
    val address: String = "",
    val boxId: String = "",
    val boxLat: Double? = null,
    val boxLon: Double? = null,
    val contact1Name: String = "",
    val contact1Phone: String = "",
    val contact2Name: String = "",
    val contact2Phone: String = "",
    // Fields below mirror the backend household record (name, age, blood group, allergies,
    // conditions and medications above are NOT in the backend and never leave the phone).
    val floor: String = "",
    val landmark: String = "",
    val dependency: String = "UNKNOWN",
    val canWalk: Boolean = false,
    val backupHours: String = "",
    val nextDialysisDue: String = "", // ISO-8601 instant, or empty
    val consent: Boolean = false,
    val serverUpdatedAt: String = "", // household.updated_at at the last sync
    val dirty: Boolean = false,       // local edits to synced fields not yet pushed
)

/** Read-only copy of this household's alerts, so request status is visible offline. */
@Entity(tableName = "alerts")
data class CachedAlert(
    @PrimaryKey val id: Long,
    val event: String,
    val status: String,      // New, Assigned, Reached, Closed
    val receivedAt: String,
    val route: String,
    val withdrawn: Boolean,
    val assignments: String, // e.g. "Ambulance (Assigned)"
)

enum class PlaceType(val label: String, val color: Int) {
    HOSPITAL("Hospital", 0xFFE53935.toInt()),   // hospitals, clinics, doctors
    MEDICAL("Medical", 0xFF2E9E5B.toInt()),     // pharmacies, the "medicals"
    FIRE("Fire & rescue", 0xFFEF6C00.toInt()),
    NGO("NGO", 0xFF8E44AD.toInt()),
    SHOP("Shop", 0xFFF2A900.toInt()),           // essential supplies: supermarkets, grocery, general stores
}

@Entity(tableName = "places", indices = [Index("lat"), Index("lon")])
data class Place(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String, // PlaceType name
    val lat: Double,
    val lon: Double,
    val phone: String = "",
) {
    val placeType: PlaceType get() = runCatching { PlaceType.valueOf(type) }.getOrDefault(PlaceType.NGO)
}

/** Zone published by responders (flood, fire, blocked road...). Drawn on the map as a circle. */
@Entity(tableName = "hazards")
data class Hazard(
    @PrimaryKey val id: Long,
    val kind: String,
    val title: String,
    val note: String,
    val lat: Double,
    val lon: Double,
    val radiusM: Int,
    val updatedAt: String,
)

/** A daily medication reminder. Dialysis reminders come from the profile's next dialysis date instead. */
@Entity(tableName = "reminders")
data class Reminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val hour: Int,
    val minute: Int,
    val enabled: Boolean = true,
)

/** SMS that could not be sent (no cellular service); a worker retries them. */
@Entity(tableName = "pending_sms")
data class PendingSms(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val phone: String,
    val body: String,
    val createdAt: Long,
)

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profile WHERE id = 1")
    fun observe(): Flow<Profile?>

    @Query("SELECT * FROM profile WHERE id = 1")
    suspend fun get(): Profile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(profile: Profile)
}

@Dao
interface PlaceDao {
    @Query("SELECT * FROM places WHERE lat BETWEEN :minLat AND :maxLat AND lon BETWEEN :minLon AND :maxLon")
    suspend fun inBox(minLat: Double, maxLat: Double, minLon: Double, maxLon: Double): List<Place>

    @Query("SELECT COUNT(*) FROM places")
    suspend fun count(): Int

    @Insert
    suspend fun insertAll(places: List<Place>)

    @Query("DELETE FROM places")
    suspend fun clear()

    @Transaction
    suspend fun replaceAll(places: List<Place>) {
        clear()
        insertAll(places)
    }
}

@Dao
interface HazardDao {
    @Query("SELECT * FROM hazards ORDER BY id DESC")
    fun observe(): Flow<List<Hazard>>

    @Query("DELETE FROM hazards")
    suspend fun clear()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(hazards: List<Hazard>)

    @Transaction
    suspend fun replaceAll(hazards: List<Hazard>) {
        clear()
        insertAll(hazards)
    }
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders ORDER BY hour, minute")
    fun observe(): Flow<List<Reminder>>

    @Query("SELECT * FROM reminders WHERE enabled = 1")
    suspend fun enabled(): List<Reminder>

    @Insert
    suspend fun insert(reminder: Reminder): Long

    @Query("UPDATE reminders SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface SmsDao {
    @Insert
    suspend fun insert(sms: PendingSms)

    @Query("SELECT * FROM pending_sms ORDER BY id")
    suspend fun all(): List<PendingSms>

    @Query("DELETE FROM pending_sms WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface AlertDao {
    @Query("SELECT * FROM alerts ORDER BY id DESC")
    fun observe(): Flow<List<CachedAlert>>

    @Query("DELETE FROM alerts")
    suspend fun clear()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(alerts: List<CachedAlert>)

    @Transaction
    suspend fun replaceAll(alerts: List<CachedAlert>) {
        clear()
        insertAll(alerts)
    }
}

@Database(
    entities = [Profile::class, Place::class, PendingSms::class, CachedAlert::class, Hazard::class, Reminder::class],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun placeDao(): PlaceDao
    abstract fun smsDao(): SmsDao
    abstract fun alertDao(): AlertDao
    abstract fun hazardDao(): HazardDao
    abstract fun reminderDao(): ReminderDao

    companion object {
        @Volatile private var instance: AppDatabase? = null
        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "lifeline.db")
                // Pre-release: schema changes wipe local data. Replace with real Migrations
                // before this app is installed by anyone whose data matters.
                .fallbackToDestructiveMigration()
                .build().also { instance = it }
        }
    }
}
