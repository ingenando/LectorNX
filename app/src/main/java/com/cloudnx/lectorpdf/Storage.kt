package com.cloudnx.lectorpdf

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(tableName = "documents")
data class Document(
    @PrimaryKey val uri: String,
    val originalName: String,
    val name: String,
    val pages: Int,
    val bytes: Long,
    val opened: Long,
    val recent: Boolean = true,
    val page: Int = 0,
    val scroll: Float = 0f,
    val zoom: Float = 1f,
    val horizontal: Float = 0.5f,
    val savedCopy: String? = null,
    val formData: String = "{}",
    @ColumnInfo(defaultValue = "0") val favorite: Boolean = false
)

@Entity(tableName = "bookmarks", primaryKeys = ["uri", "page"])
data class Bookmark(val uri: String, val page: Int)

@Entity(tableName = "annotations", indices = [Index("uri")])
data class Annotation(
    @PrimaryKey val id: String,
    val uri: String,
    val page: Int,
    val kind: String,
    val color: Int,
    val geometry: String,
    val text: String = "",
    val size: Float = 14f,
    val auto: Boolean = true
) {
    fun boxes(): List<Box> = geometry.split(';').mapNotNull { item ->
        val coords = item.split(',').mapNotNull(String::toFloatOrNull)
        if (coords.size == 4) Box(coords[0], coords[1], coords[2], coords[3]) else null
    }
}

@Dao
interface LibraryDao {
    @Query("SELECT * FROM documents ORDER BY opened DESC") fun library(): Flow<List<Document>>
    @Query("SELECT * FROM documents WHERE uri = :uri") suspend fun find(uri: String): Document?
    @Upsert suspend fun put(document: Document)
    @Query("UPDATE documents SET page = :page, scroll = :scroll, zoom = :zoom, horizontal = :horizontal WHERE uri = :uri")
    suspend fun progress(uri: String, page: Int, scroll: Float, zoom: Float, horizontal: Float)
    @Query("UPDATE documents SET name = :name WHERE uri = :uri") suspend fun rename(uri: String, name: String)
    @Query("UPDATE documents SET recent = 0 WHERE uri = :uri") suspend fun hide(uri: String)
    @Query("UPDATE documents SET favorite = 1 - favorite WHERE uri = :uri") suspend fun toggleFavorite(uri: String)
    @Query("UPDATE documents SET savedCopy = :copy, formData = :formData WHERE uri = :uri") suspend fun saveCopy(uri: String, copy: String, formData: String)
    @Query("UPDATE documents SET formData = :formData WHERE uri = :uri") suspend fun saveForm(uri: String, formData: String)
    @Query("SELECT * FROM bookmarks WHERE uri = :uri ORDER BY page") fun bookmarks(uri: String): Flow<List<Bookmark>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun bookmark(bookmark: Bookmark)
    @Query("DELETE FROM bookmarks WHERE uri = :uri AND page = :page") suspend fun unbookmark(uri: String, page: Int)
    @Query("SELECT * FROM annotations WHERE uri = :uri ORDER BY page, rowid") fun annotations(uri: String): Flow<List<Annotation>>
    @Upsert suspend fun annotate(annotation: Annotation)
    @Query("DELETE FROM annotations WHERE id = :id") suspend fun deleteAnnotation(id: String)
    @Upsert suspend fun putAnnotations(values: List<Annotation>)
    @Query("DELETE FROM annotations WHERE id IN (:ids)") suspend fun deleteAnnotations(ids: List<String>)

    @Transaction
    suspend fun applyAnnotations(removed: List<String>, changed: List<Annotation>) {
        // Keep SQLite's bind parameters bounded for a selection spanning many pages.
        for (chunk in removed.chunked(500)) deleteAnnotations(chunk)
        if (changed.isNotEmpty()) putAnnotations(changed)
    }
}

internal val addFavorites = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE documents ADD COLUMN favorite INTEGER NOT NULL DEFAULT 0")
    }
}

@Database(entities = [Document::class, Bookmark::class, Annotation::class], version = 2)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao
}

enum class Appearance(@get:androidx.annotation.StringRes val labelRes: Int) {
    SYSTEM(R.string.appearance_system),
    LIGHT(R.string.appearance_light),
    DARK(R.string.appearance_dark)
}
enum class Reading(@get:androidx.annotation.StringRes val labelRes: Int) {
    DAY(R.string.reading_day),
    SEPIA(R.string.reading_sepia),
    NIGHT(R.string.reading_night)
}
enum class Accent(@get:androidx.annotation.StringRes val labelRes: Int) {
    DYNAMIC(R.string.accent_dynamic),
    BLUE(R.string.accent_blue),
    GREEN(R.string.accent_green),
    PURPLE(R.string.accent_purple),
    ORANGE(R.string.accent_orange)
}
enum class MarkColor(@get:androidx.annotation.StringRes val labelRes: Int, val argb: Int) {
    YELLOW(R.string.mark_color_yellow, 0xFFFFD648.toInt()),
    GREEN(R.string.mark_color_green, 0xFF62CE80.toInt()),
    BLUE(R.string.mark_color_blue, 0xFF52A5FF.toInt()),
    PINK(R.string.mark_color_pink, 0xFFEF80AF.toInt()),
    ORANGE(R.string.mark_color_orange, 0xFFFF974B.toInt());
}

internal data class MigratedAppearance(
    val appearance: Appearance,
    val amoled: Boolean,
    val reading: Reading
)

/**
 * Pure migration helper for legacy DataStore appearance values:
 * - "SEPIA" -> Appearance.LIGHT, amoled = false, Reading.SEPIA
 * - "AMOLED" -> Appearance.DARK, amoled = true, keeps existing Reading
 * - "DARK" / "LIGHT" / "SYSTEM" -> mapped directly with stored amoled flag
 */
internal fun migrateAppearancePrefs(
    rawAppearance: String?,
    rawAmoled: Boolean?,
    rawReading: String?
): MigratedAppearance {
    val storedReading = Reading.entries.find { it.name == rawReading } ?: Reading.DAY
    return when (rawAppearance) {
        "SEPIA" -> MigratedAppearance(
            appearance = Appearance.LIGHT,
            amoled = false,
            reading = Reading.SEPIA
        )
        "AMOLED" -> MigratedAppearance(
            appearance = Appearance.DARK,
            amoled = true,
            reading = storedReading
        )
        "DARK" -> MigratedAppearance(
            appearance = Appearance.DARK,
            amoled = rawAmoled ?: false,
            reading = storedReading
        )
        "LIGHT" -> MigratedAppearance(
            appearance = Appearance.LIGHT,
            amoled = rawAmoled ?: false,
            reading = storedReading
        )
        "SYSTEM" -> MigratedAppearance(
            appearance = Appearance.SYSTEM,
            amoled = rawAmoled ?: false,
            reading = storedReading
        )
        else -> MigratedAppearance(
            appearance = Appearance.SYSTEM,
            amoled = rawAmoled ?: false,
            reading = storedReading
        )
    }
}

data class Preferences(
    val appearance: Appearance = Appearance.SYSTEM,
    val amoled: Boolean = false,
    val accent: Accent = Accent.BLUE,
    val reading: Reading = Reading.DAY,
    val single: Boolean = false,
    val twoPagesLandscape: Boolean = false,
    val keepOn: Boolean = true,
    val ownBrightness: Boolean = false,
    val brightness: Float = 0.65f,
    val indicator: Boolean = true,
    val fullscreen: Boolean = false,
    val lockRotation: Boolean = false,
    val highlight: MarkColor = MarkColor.YELLOW,
    val underline: MarkColor = MarkColor.BLUE,
    val strike: MarkColor = MarkColor.PINK,
    val ink: MarkColor = MarkColor.BLUE,
    val inkWidth: Float = 2.0f,
    val autoSave: Boolean = true,
    val dpi: Int = 300
)

private val Context.lectorSettings by preferencesDataStore("lector_nx")

class SettingsRepository(private val context: Context) {
    private val store = context.lectorSettings
    private fun read(values: androidx.datastore.preferences.core.Preferences): Preferences {
        fun string(key: String) = values[stringPreferencesKey(key)]
        fun bool(key: String, fallback: Boolean) = values[booleanPreferencesKey(key)] ?: fallback
        fun number(key: String, fallback: Float) = values[floatPreferencesKey(key)] ?: fallback
        val migrated = migrateAppearancePrefs(
            rawAppearance = string("appearance"),
            rawAmoled = values[booleanPreferencesKey("amoled")],
            rawReading = string("reading")
        )
        val underline = MarkColor.entries.find { it.name == string("underline") } ?: MarkColor.BLUE
        return Preferences(
            appearance = migrated.appearance,
            amoled = migrated.amoled,
            accent = Accent.entries.find { it.name == string("accent") } ?: Accent.BLUE,
            reading = migrated.reading,
            single = bool("single", false),
            twoPagesLandscape = bool("twoPagesLandscape", false),
            keepOn = bool("keepOn", true),
            ownBrightness = bool("ownBrightness", false),
            brightness = number("brightness", 0.65f),
            indicator = bool("indicator", true),
            fullscreen = bool("fullscreen", false),
            lockRotation = bool("lockRotation", false),
            highlight = MarkColor.entries.find { it.name == string("highlight") } ?: MarkColor.YELLOW,
            underline = underline,
            strike = MarkColor.entries.find { it.name == string("strike") } ?: MarkColor.PINK,
            ink = MarkColor.entries.find { it.name == string("ink") } ?: underline,
            inkWidth = number("inkWidth", 2.0f).coerceIn(1.2f, 5.0f),
            autoSave = bool("autoSave", true),
            dpi = values[intPreferencesKey("dpi")] ?: 300
        )
    }
    val values = store.data.map(::read)
    suspend fun update(change: (Preferences) -> Preferences) {
        store.edit { values ->
            val new = change(read(values))
            values[stringPreferencesKey("appearance")] = new.appearance.name
            values[booleanPreferencesKey("amoled")] = new.amoled
            values[stringPreferencesKey("accent")] = new.accent.name
            values.remove(floatPreferencesKey("textScale"))
            values[stringPreferencesKey("reading")] = new.reading.name
            values[booleanPreferencesKey("single")] = new.single
            values[booleanPreferencesKey("twoPagesLandscape")] = new.twoPagesLandscape
            values[booleanPreferencesKey("keepOn")] = new.keepOn
            values[booleanPreferencesKey("ownBrightness")] = new.ownBrightness
            values[floatPreferencesKey("brightness")] = new.brightness
            values[booleanPreferencesKey("indicator")] = new.indicator
            values[booleanPreferencesKey("fullscreen")] = new.fullscreen
            values[booleanPreferencesKey("lockRotation")] = new.lockRotation
            values[stringPreferencesKey("highlight")] = new.highlight.name
            values[stringPreferencesKey("underline")] = new.underline.name
            values[stringPreferencesKey("strike")] = new.strike.name
            values[stringPreferencesKey("ink")] = new.ink.name
            values[floatPreferencesKey("inkWidth")] = new.inkWidth
            values[booleanPreferencesKey("autoSave")] = new.autoSave
            values[intPreferencesKey("dpi")] = new.dpi
        }
    }
    suspend fun reset() { store.edit { it.clear() } }
}
