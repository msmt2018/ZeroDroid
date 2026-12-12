package dev.zerodroid.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.zerodroid.core.model.ImportArtifact
import dev.zerodroid.core.model.ImportArtifactId
import dev.zerodroid.core.model.ImportKind
import dev.zerodroid.core.model.ImportSource
import dev.zerodroid.core.model.ImportStage
import dev.zerodroid.core.model.ImageFormat
import dev.zerodroid.core.model.GuestDeviceIdentity
import dev.zerodroid.core.model.VmState

data class StoredVmRecord(
    val id: String,
    val name: String,
    val profile: String,
    val vcpus: Int,
    val memoryGiB: Int,
    val densityDpi: Int,
    val identity: GuestDeviceIdentity,
    val state: VmState
)

data class StoredParsedSystemRecord(
    val id: String,
    val displayName: String,
    val sourceArtifactIdsJson: String,
    val partitionsJson: String,
    val compatibilityJson: String,
    val sourceSha256: String?,
    val inspectedAtEpochMillis: Long
)

/**
 * Small, versioned SQLite persistence layer for the Host app.
 *
 * It stores SAF references and inspection metadata, not imported image payloads.
 * Document URI permissions must remain granted by Android; losing a permission
 * is reported by the import pipeline rather than silently treating the file as present.
 */
class ZeroDroidStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE imports (
                id TEXT PRIMARY KEY NOT NULL,
                kind TEXT NOT NULL,
                uri TEXT NOT NULL,
                display_name TEXT NOT NULL,
                declared_size INTEGER,
                sha256 TEXT,
                stage TEXT NOT NULL,
                detected_format TEXT NOT NULL,
                progress_permille INTEGER NOT NULL,
                bytes_processed INTEGER NOT NULL,
                diagnostic_code TEXT
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE vm_profiles (
                id TEXT PRIMARY KEY NOT NULL,
                display_name TEXT NOT NULL,
                guest_profile TEXT NOT NULL,
                vcpus INTEGER NOT NULL,
                memory_gib INTEGER NOT NULL,
                density_dpi INTEGER NOT NULL,
                guest_serial TEXT NOT NULL,
                guest_wifi_mac TEXT NOT NULL,
                guest_imei TEXT,
                state TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE parsed_systems (
                id TEXT PRIMARY KEY NOT NULL,
                display_name TEXT NOT NULL,
                source_artifact_ids_json TEXT NOT NULL,
                partitions_json TEXT NOT NULL,
                compatibility_json TEXT NOT NULL,
                source_sha256 TEXT,
                inspected_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX imports_stage_idx ON imports(stage)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Versioned migrations are added here. Never drop user-import metadata on upgrade.
        if (oldVersion < 2) {
            // Reserved for the first schema migration.
        }
    }

    fun saveImport(artifact: ImportArtifact) {
        val values = ContentValues().apply {
            put("id", artifact.id.value)
            put("kind", artifact.kind.name)
            put("uri", artifact.source.uri)
            put("display_name", artifact.source.displayName)
            put("declared_size", artifact.source.declaredSizeBytes)
            put("sha256", artifact.source.sha256)
            put("stage", artifact.stage.name)
            put("detected_format", artifact.detectedFormat.name)
            put("progress_permille", artifact.progressPermille)
            put("bytes_processed", artifact.bytesProcessed)
            put("diagnostic_code", artifact.diagnosticCode)
        }
        writableDatabase.insertWithOnConflict("imports", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadImports(): List<ImportArtifact> {
        val result = mutableListOf<ImportArtifact>()
        readableDatabase.query(
            "imports", null, null, null, null, null, "rowid DESC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += ImportArtifact(
                    id = ImportArtifactId(cursor.getString(cursor.getColumnIndexOrThrow("id"))),
                    kind = ImportKind.valueOf(cursor.getString(cursor.getColumnIndexOrThrow("kind"))),
                    source = ImportSource(
                        uri = cursor.getString(cursor.getColumnIndexOrThrow("uri")),
                        displayName = cursor.getString(cursor.getColumnIndexOrThrow("display_name")),
                        declaredSizeBytes = cursor.nullableLong("declared_size"),
                        sha256 = cursor.nullableString("sha256")
                    ),
                    stage = ImportStage.valueOf(cursor.getString(cursor.getColumnIndexOrThrow("stage"))),
                    detectedFormat = ImageFormat.valueOf(cursor.getString(cursor.getColumnIndexOrThrow("detected_format"))),
                    progressPermille = cursor.getInt(cursor.getColumnIndexOrThrow("progress_permille")),
                    bytesProcessed = cursor.getLong(cursor.getColumnIndexOrThrow("bytes_processed")),
                    diagnosticCode = cursor.nullableString("diagnostic_code")
                )
            }
        }
        return result
    }

    fun saveVm(vm: StoredVmRecord) {
        val values = ContentValues().apply {
            put("id", vm.id)
            put("display_name", vm.name)
            put("guest_profile", vm.profile)
            put("vcpus", vm.vcpus)
            put("memory_gib", vm.memoryGiB)
            put("density_dpi", vm.densityDpi)
            put("guest_serial", vm.identity.serialNumber)
            put("guest_wifi_mac", vm.identity.wifiMacAddress)
            put("guest_imei", vm.identity.imei)
            put("state", vm.state.name)
        }
        writableDatabase.insertWithOnConflict("vm_profiles", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadVms(): List<StoredVmRecord> {
        val result = mutableListOf<StoredVmRecord>()
        readableDatabase.query("vm_profiles", null, null, null, null, null, "rowid DESC").use { cursor ->
            while (cursor.moveToNext()) {
                result += StoredVmRecord(
                    id = cursor.getString(cursor.getColumnIndexOrThrow("id")),
                    name = cursor.getString(cursor.getColumnIndexOrThrow("display_name")),
                    profile = cursor.getString(cursor.getColumnIndexOrThrow("guest_profile")),
                    vcpus = cursor.getInt(cursor.getColumnIndexOrThrow("vcpus")),
                    memoryGiB = cursor.getInt(cursor.getColumnIndexOrThrow("memory_gib")),
                    densityDpi = cursor.getInt(cursor.getColumnIndexOrThrow("density_dpi")),
                    identity = GuestDeviceIdentity(
                        serialNumber = cursor.getString(cursor.getColumnIndexOrThrow("guest_serial")),
                        wifiMacAddress = cursor.getString(cursor.getColumnIndexOrThrow("guest_wifi_mac")),
                        imei = cursor.nullableString("guest_imei")
                    ),
                    state = VmState.valueOf(cursor.getString(cursor.getColumnIndexOrThrow("state")))
                )
            }
        }
        return result
    }

    fun saveParsedSystem(system: StoredParsedSystemRecord) {
        val values = ContentValues().apply {
            put("id", system.id)
            put("display_name", system.displayName)
            put("source_artifact_ids_json", system.sourceArtifactIdsJson)
            put("partitions_json", system.partitionsJson)
            put("compatibility_json", system.compatibilityJson)
            put("source_sha256", system.sourceSha256)
            put("inspected_at", system.inspectedAtEpochMillis)
        }
        writableDatabase.insertWithOnConflict("parsed_systems", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadParsedSystems(): List<StoredParsedSystemRecord> {
        val result = mutableListOf<StoredParsedSystemRecord>()
        readableDatabase.query("parsed_systems", null, null, null, null, null, "inspected_at DESC").use { cursor ->
            while (cursor.moveToNext()) {
                result += StoredParsedSystemRecord(
                    id = cursor.getString(cursor.getColumnIndexOrThrow("id")),
                    displayName = cursor.getString(cursor.getColumnIndexOrThrow("display_name")),
                    sourceArtifactIdsJson = cursor.getString(cursor.getColumnIndexOrThrow("source_artifact_ids_json")),
                    partitionsJson = cursor.getString(cursor.getColumnIndexOrThrow("partitions_json")),
                    compatibilityJson = cursor.getString(cursor.getColumnIndexOrThrow("compatibility_json")),
                    sourceSha256 = cursor.nullableString("source_sha256"),
                    inspectedAtEpochMillis = cursor.getLong(cursor.getColumnIndexOrThrow("inspected_at"))
                )
            }
        }
        return result
    }

    private fun android.database.Cursor.nullableString(column: String): String? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getString(index)
    }

    private fun android.database.Cursor.nullableLong(column: String): Long? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getLong(index)
    }

    private companion object {
        const val DATABASE_NAME = "zerodroid-host.db"
        const val DATABASE_VERSION = 1
    }
}
