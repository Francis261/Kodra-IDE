package com.kodra.ide.builder

import com.kodra.ide.compiler.ir.IrApp
import com.kodra.ide.core.PlatformCapability
import com.kodra.ide.core.PlatformCapabilityMapper

/**
 * Metadata describing a real generated native Android stdlib module.
 */
data class StdLibModuleDescriptor(
    val id: String,
    val capability: PlatformCapability,
    val className: String,
    val fileName: String,
    val summary: String,
    val minApi: Int = 24
)

/**
 * Pure-Kotlin generator emitting real, zero-mock, Android SDK-backed standard library
 * bridge files inside exported Android projects.
 *
 * Only emits modules corresponding to the app's derived [PlatformCapability] set so
 * generated projects remain lean and least-privilege.
 *
 * Zero Android SDK imports inside `:kodra-core`.
 */
object AndroidStdLibGenerator {

    val CATALOG: List<StdLibModuleDescriptor> = listOf(
        StdLibModuleDescriptor(
            id = "kodra:permissions",
            capability = PlatformCapability.PERMISSIONS,
            className = "KodraPermissions",
            fileName = "KodraPermissions.kt",
            summary = "Runtime permission grant checker (API 23+ checkSelfPermission)"
        ),
        StdLibModuleDescriptor(
            id = "kodra:device",
            capability = PlatformCapability.UI,
            className = "KodraDeviceInfo",
            fileName = "KodraDeviceInfo.kt",
            summary = "Live device hardware, OS version, display metrics, and app version info"
        ),
        StdLibModuleDescriptor(
            id = "kodra:notifications",
            capability = PlatformCapability.NOTIFICATIONS,
            className = "KodraNotifications",
            fileName = "KodraNotifications.kt",
            summary = "NotificationChannel (API 26+) and NotificationManager posting with API 33+ POST_NOTIFICATIONS check"
        ),
        StdLibModuleDescriptor(
            id = "kodra:database",
            capability = PlatformCapability.SQLITE,
            className = "KodraSqlite",
            fileName = "KodraSqlite.kt",
            summary = "Parameterized SQLiteOpenHelper wrapper for local relational storage"
        ),
        StdLibModuleDescriptor(
            id = "kodra:sensors",
            capability = PlatformCapability.SENSORS,
            className = "KodraSensors",
            fileName = "KodraSensors.kt",
            summary = "SensorManager accelerometer, gyroscope, pressure, and light event listeners"
        ),
        StdLibModuleDescriptor(
            id = "kodra:location",
            capability = PlatformCapability.LOCATION,
            className = "KodraLocation",
            fileName = "KodraLocation.kt",
            summary = "LocationManager last-known position & update checks guarded by runtime location permissions"
        ),
        StdLibModuleDescriptor(
            id = "kodra:media",
            capability = PlatformCapability.MEDIA_PLAYBACK,
            className = "KodraMediaPlayer",
            fileName = "KodraMediaPlayer.kt",
            summary = "android.media.MediaPlayer async playback controller"
        ),
        StdLibModuleDescriptor(
            id = "kodra:audio",
            capability = PlatformCapability.MICROPHONE,
            className = "KodraAudioRecorder",
            fileName = "KodraAudioRecorder.kt",
            summary = "MediaRecorder audio capture guarded by RECORD_AUDIO runtime permission"
        ),
        StdLibModuleDescriptor(
            id = "kodra:camera",
            capability = PlatformCapability.CAMERA,
            className = "KodraCamera",
            fileName = "KodraCamera.kt",
            summary = "System camera capture intent helper (MediaStore.ACTION_IMAGE_CAPTURE)"
        ),
        StdLibModuleDescriptor(
            id = "kodra:bluetooth",
            capability = PlatformCapability.BLUETOOTH,
            className = "KodraBluetooth",
            fileName = "KodraBluetooth.kt",
            summary = "BluetoothManager adapter state and bonded device query guarded by BLUETOOTH_CONNECT (API 31+)"
        ),
        StdLibModuleDescriptor(
            id = "kodra:background",
            capability = PlatformCapability.BACKGROUND_WORK,
            className = "KodraBackgroundWork",
            fileName = "KodraBackgroundWork.kt",
            summary = "JobScheduler one-shot and periodic background job scheduling (API 24+)"
        )
    )

    /**
     * Generates only the native stdlib Kotlin files needed for [capabilities]
     * (always including `KodraPermissions` when any runtime-permission capability is used).
     */
    fun generate(
        ir: IrApp,
        extraCapabilities: Set<PlatformCapability> = emptySet()
    ): Map<String, String> {
        val activeCaps = (ir.requiredCapabilities + extraCapabilities).toSet()
        val pkg = ir.packageName
        val pkgPath = pkg.replace('.', '/')
        val out = linkedMapOf<String, String>()

        val needsRuntimeHelper = activeCaps.any { cap ->
            PlatformCapabilityMapper.androidSpecsFor(cap).any { it.isRuntime }
        } || PlatformCapability.PERMISSIONS in activeCaps

        if (needsRuntimeHelper) {
            out["app/src/main/java/$pkgPath/stdlib/KodraPermissions.kt"] = genPermissions(pkg)
        }
        if (PlatformCapability.UI in activeCaps || PlatformCapability.PERMISSIONS in activeCaps) {
            out["app/src/main/java/$pkgPath/stdlib/KodraDeviceInfo.kt"] = genDeviceInfo(pkg)
        }
        if (PlatformCapability.NOTIFICATIONS in activeCaps) {
            out["app/src/main/java/$pkgPath/stdlib/KodraNotifications.kt"] = genNotifications(pkg)
        }
        if (PlatformCapability.SQLITE in activeCaps) {
            out["app/src/main/java/$pkgPath/stdlib/KodraSqlite.kt"] = genSqlite(pkg)
        }
        if (PlatformCapability.SENSORS in activeCaps) {
            out["app/src/main/java/$pkgPath/stdlib/KodraSensors.kt"] = genSensors(pkg)
        }
        if (PlatformCapability.LOCATION in activeCaps) {
            out["app/src/main/java/$pkgPath/stdlib/KodraLocation.kt"] = genLocation(pkg)
        }
        if (PlatformCapability.MEDIA_PLAYBACK in activeCaps) {
            out["app/src/main/java/$pkgPath/stdlib/KodraMediaPlayer.kt"] = genMediaPlayer(pkg)
        }
        if (PlatformCapability.MICROPHONE in activeCaps) {
            out["app/src/main/java/$pkgPath/stdlib/KodraAudioRecorder.kt"] = genAudioRecorder(pkg)
        }
        if (PlatformCapability.CAMERA in activeCaps) {
            out["app/src/main/java/$pkgPath/stdlib/KodraCamera.kt"] = genCamera(pkg)
        }
        if (PlatformCapability.BLUETOOTH in activeCaps) {
            out["app/src/main/java/$pkgPath/stdlib/KodraBluetooth.kt"] = genBluetooth(pkg)
        }
        if (PlatformCapability.BACKGROUND_WORK in activeCaps) {
            out["app/src/main/java/$pkgPath/stdlib/KodraBackgroundWork.kt"] = genBackgroundWork(pkg)
        }
        return out
    }

    private fun genPermissions(pkg: String): String = """
package $pkg.stdlib

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Real Android runtime permission helper generated by Kodra.
 */
object KodraPermissions {
    fun isGranted(context: Context, permission: String): Boolean {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    fun missing(context: Context, permissions: List<String>): List<String> =
        permissions.filter { !isGranted(context, it) }

    fun canPostNotifications(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            isGranted(context, "android.permission.POST_NOTIFICATIONS")
}
""".trimIndent()

    private fun genDeviceInfo(pkg: String): String = """
package $pkg.stdlib

import android.content.Context
import android.os.Build

data class KodraDeviceSnapshot(
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdkInt: Int,
    val widthPx: Int,
    val heightPx: Int,
    val density: Float,
    val appVersionName: String
)

/**
 * Real device hardware and OS telemetry helper generated by Kodra.
 */
object KodraDeviceInfo {
    fun snapshot(context: Context): KodraDeviceSnapshot {
        val dm = context.resources.displayMetrics
        val pkgInfo = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        return KodraDeviceSnapshot(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            androidVersion = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            widthPx = dm.widthPixels,
            heightPx = dm.heightPixels,
            density = dm.density,
            appVersionName = pkgInfo?.versionName.orEmpty()
        )
    }
}
""".trimIndent()

    private fun genNotifications(pkg: String): String = """
package $pkg.stdlib

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build

/**
 * Real Android NotificationManager wrapper generated by Kodra.
 */
object KodraNotifications {
    fun ensureChannel(
        context: Context,
        channelId: String,
        channelName: String,
        importance: Int = NotificationManager.IMPORTANCE_DEFAULT
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(NotificationChannel(channelId, channelName, importance))
        }
    }

    fun show(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        body: String,
        smallIconRes: Int
    ): Result<Unit> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !KodraPermissions.isGranted(context, "android.permission.POST_NOTIFICATIONS")
        ) {
            return Result.failure(SecurityException("POST_NOTIFICATIONS permission not granted."))
        }
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return Result.failure(IllegalStateException("NotificationManager unavailable."))
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        val notification = builder
            .setSmallIcon(smallIconRes)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .build()
        nm.notify(notificationId, notification)
        return Result.success(Unit)
    }

    fun cancel(context: Context, notificationId: Int) {
        context.getSystemService(NotificationManager::class.java)?.cancel(notificationId)
    }
}
""".trimIndent()

    private fun genSqlite(pkg: String): String = """
package $pkg.stdlib

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Parameterized Android SQLite helper generated by Kodra (zero raw string SQL concatenation).
 */
class KodraSqlite(
    context: Context,
    dbName: String = "kodra_app.db",
    dbVersion: Int = 1,
    private val schemaStatements: List<String> = emptyList()
) : SQLiteOpenHelper(context, dbName, null, dbVersion) {

    override fun onCreate(db: SQLiteDatabase) {
        schemaStatements.forEach { sql -> db.execSQL(sql) }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Explicit migration hooks should be provided by app modules before destructive upgrades.
    }

    fun exec(sql: String, args: Array<Any?> = emptyArray()) {
        writableDatabase.execSQL(sql, args)
    }

    fun insert(table: String, values: Map<String, Any?>): Long {
        val cv = ContentValues()
        values.forEach { (k, v) ->
            when (v) {
                null -> cv.putNull(k)
                is String -> cv.put(k, v)
                is Int -> cv.put(k, v)
                is Long -> cv.put(k, v)
                is Float -> cv.put(k, v)
                is Double -> cv.put(k, v)
                is Boolean -> cv.put(k, v)
                is ByteArray -> cv.put(k, v)
                else -> cv.put(k, v.toString())
            }
        }
        return writableDatabase.insert(table, null, cv)
    }

    fun delete(table: String, whereClause: String?, whereArgs: Array<String>?): Int =
        writableDatabase.delete(table, whereClause, whereArgs)

    fun query(sql: String, selectionArgs: Array<String> = emptyArray()): List<Map<String, Any?>> {
        val rows = mutableListOf<Map<String, Any?>>()
        readableDatabase.rawQuery(sql, selectionArgs).use { cursor ->
            val cols = cursor.columnNames
            while (cursor.moveToNext()) {
                val row = linkedMapOf<String, Any?>()
                cols.forEachIndexed { idx, name ->
                    row[name] = when (cursor.getType(idx)) {
                        Cursor.FIELD_TYPE_NULL -> null
                        Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(idx)
                        Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(idx)
                        Cursor.FIELD_TYPE_BLOB -> cursor.getBlob(idx)
                        else -> cursor.getString(idx)
                    }
                }
                rows.add(row)
            }
        }
        return rows
    }
}
""".trimIndent()

    private fun genSensors(pkg: String): String = """
package $pkg.stdlib

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * Real Android SensorManager wrapper generated by Kodra.
 */
class KodraSensors(context: Context) {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val listeners = mutableListOf<SensorEventListener>()

    fun hasSensor(sensorType: Int): Boolean = manager?.getDefaultSensor(sensorType) != null

    fun listen(
        sensorType: Int,
        samplingPeriodUs: Int = SensorManager.SENSOR_DELAY_UI,
        onReading: (values: FloatArray, timestampNs: Long) -> Unit
    ): Boolean {
        val sm = manager ?: return false
        val sensor = sm.getDefaultSensor(sensorType) ?: return false
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                onReading(event.values.copyOf(), event.timestamp)
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        val registered = sm.registerListener(listener, sensor, samplingPeriodUs)
        if (registered) listeners.add(listener)
        return registered
    }

    fun stopAll() {
        val sm = manager ?: return
        listeners.forEach { sm.unregisterListener(it) }
        listeners.clear()
    }

    companion object {
        const val ACCELEROMETER = Sensor.TYPE_ACCELEROMETER
        const val GYROSCOPE = Sensor.TYPE_GYROSCOPE
        const val PRESSURE = Sensor.TYPE_PRESSURE
        const val LIGHT = Sensor.TYPE_LIGHT
    }
}
""".trimIndent()

    private fun genLocation(pkg: String): String = """
package $pkg.stdlib

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager

data class KodraLocationPoint(
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double,
    val accuracyMeters: Float,
    val timestampMs: Long,
    val provider: String
)

/**
 * Real Android LocationManager wrapper with strict runtime permission checks.
 */
object KodraLocation {
    fun hasPermission(context: Context): Boolean =
        KodraPermissions.isGranted(context, "android.permission.ACCESS_FINE_LOCATION") ||
            KodraPermissions.isGranted(context, "android.permission.ACCESS_COARSE_LOCATION")

    @SuppressLint("MissingPermission")
    fun lastKnown(context: Context): Result<KodraLocationPoint?> {
        if (!hasPermission(context)) {
            return Result.failure(SecurityException("Location permission not granted."))
        }
        val lm = context.getSystemService(LocationManager::class.java)
            ?: return Result.failure(IllegalStateException("LocationManager unavailable."))
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        val best: Location? = providers
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        return Result.success(
            best?.let {
                KodraLocationPoint(
                    latitude = it.latitude,
                    longitude = it.longitude,
                    altitudeMeters = it.altitude,
                    accuracyMeters = it.accuracy,
                    timestampMs = it.time,
                    provider = it.provider.orEmpty()
                )
            }
        )
    }
}
""".trimIndent()

    private fun genMediaPlayer(pkg: String): String = """
package $pkg.stdlib

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri

/**
 * Real Android MediaPlayer async playback controller generated by Kodra.
 */
class KodraMediaPlayer {
    private var player: MediaPlayer? = null

    fun play(
        context: Context,
        source: Uri,
        onPrepared: () -> Unit = {},
        onCompleted: () -> Unit = {},
        onError: (what: Int, extra: Int) -> Unit = { _, _ -> }
    ) {
        release()
        val mp = MediaPlayer()
        mp.setDataSource(context, source)
        mp.setOnPreparedListener {
            it.start()
            onPrepared()
        }
        mp.setOnCompletionListener { onCompleted() }
        mp.setOnErrorListener { _, what, extra ->
            onError(what, extra)
            true
        }
        mp.prepareAsync()
        player = mp
    }

    fun pause() { player?.takeIf { it.isPlaying }?.pause() }
    fun resume() { player?.takeIf { !it.isPlaying }?.start() }
    fun seekTo(ms: Int) { player?.seekTo(ms.coerceAtLeast(0)) }
    fun stop() { player?.stop() }
    fun positionMs(): Int = player?.currentPosition ?: 0
    fun durationMs(): Int = player?.duration ?: 0

    fun release() {
        player?.release()
        player = null
    }
}
""".trimIndent()

    private fun genAudioRecorder(pkg: String): String = """
package $pkg.stdlib

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/**
 * Real Android MediaRecorder helper guarded by RECORD_AUDIO permission.
 */
class KodraAudioRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    var currentFile: File? = null
        private set

    fun start(outputFile: File = File(context.cacheDir, "kodra_recording_${'$'}{System.currentTimeMillis()}.m4a")): Result<File> {
        if (!KodraPermissions.isGranted(context, "android.permission.RECORD_AUDIO")) {
            return Result.failure(SecurityException("RECORD_AUDIO permission not granted."))
        }
        stop()
        return runCatching {
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setOutputFile(outputFile.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            currentFile = outputFile
            outputFile
        }
    }

    fun stop(): File? {
        val file = currentFile
        runCatching { recorder?.stop() }
        recorder?.release()
        recorder = null
        currentFile = null
        return file
    }
}
""".trimIndent()

    private fun genCamera(pkg: String): String = """
package $pkg.stdlib

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore

/**
 * Zero-dependency camera capture intent helper generated by Kodra.
 */
object KodraCamera {
    fun hasCameraHardware(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

    fun hasCameraPermission(context: Context): Boolean =
        KodraPermissions.isGranted(context, "android.permission.CAMERA")

    fun createCaptureIntent(outputUri: Uri): Intent =
        Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, outputUri)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
}
""".trimIndent()

    private fun genBluetooth(pkg: String): String = """
package $pkg.stdlib

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Build

data class KodraBluetoothDevice(
    val name: String,
    val address: String
)

/**
 * Real Android BluetoothManager helper guarded by BLUETOOTH_CONNECT on API 31+.
 */
object KodraBluetooth {
    fun isEnabled(context: Context): Boolean =
        context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true

    @SuppressLint("MissingPermission")
    fun bondedDevices(context: Context): Result<List<KodraBluetoothDevice>> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !KodraPermissions.isGranted(context, "android.permission.BLUETOOTH_CONNECT")
        ) {
            return Result.failure(SecurityException("BLUETOOTH_CONNECT permission not granted."))
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: return Result.failure(IllegalStateException("Bluetooth adapter unavailable."))
        val devices = adapter.bondedDevices.orEmpty().map {
            KodraBluetoothDevice(name = it.name.orEmpty(), address = it.address.orEmpty())
        }
        return Result.success(devices)
    }
}
""".trimIndent()

    private fun genBackgroundWork(pkg: String): String = """
package $pkg.stdlib

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

/**
 * Zero-dependency Android JobScheduler helper (API 24+) generated by Kodra.
 */
object KodraBackgroundWork {
    fun scheduleOneShot(
        context: Context,
        jobId: Int,
        serviceClass: Class<out JobService>,
        delayMs: Long = 0L,
        requiresNetwork: Boolean = false
    ): Boolean {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return false
        val info = JobInfo.Builder(jobId, ComponentName(context, serviceClass))
            .setMinimumLatency(delayMs.coerceAtLeast(0L))
            .setRequiredNetworkType(if (requiresNetwork) JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_NONE)
            .build()
        return scheduler.schedule(info) == JobScheduler.RESULT_SUCCESS
    }

    fun cancel(context: Context, jobId: Int) {
        context.getSystemService(JobScheduler::class.java)?.cancel(jobId)
    }
}
""".trimIndent()
}
