package com.kodra.ide.builder.ios

import com.kodra.ide.compiler.ir.IrApp
import com.kodra.ide.core.PlatformCapability

data class IosStdLibModuleDescriptor(
    val id: String,
    val capability: PlatformCapability,
    val fileName: String,
    val framework: String,
    val summary: String
)

/**
 * Capability-scoped Swift native standard library generator for exported iOS Xcode projects.
 * Emits only real Apple SDK wrappers needed by the app's derived [PlatformCapability] set.
 */
object IosStdLibGenerator {

    val CATALOG: List<IosStdLibModuleDescriptor> = listOf(
        IosStdLibModuleDescriptor("kodra:keychain", PlatformCapability.KEYCHAIN, "KodraKeychain.swift", "Security", "Keychain generic password storage"),
        IosStdLibModuleDescriptor("kodra:permissions", PlatformCapability.PERMISSIONS, "KodraPermissions.swift", "Foundation", "Unified iOS runtime permission helpers"),
        IosStdLibModuleDescriptor("kodra:notifications", PlatformCapability.NOTIFICATIONS, "KodraNotifications.swift", "UserNotifications", "Local notification authorization and scheduling"),
        IosStdLibModuleDescriptor("kodra:sqlite", PlatformCapability.SQLITE, "KodraSQLite.swift", "SQLite3", "Local SQLite database wrapper"),
        IosStdLibModuleDescriptor("kodra:sensors", PlatformCapability.SENSORS, "KodraSensors.swift", "CoreMotion", "Accelerometer and device motion updates"),
        IosStdLibModuleDescriptor("kodra:location", PlatformCapability.LOCATION, "KodraLocation.swift", "CoreLocation", "Foreground location updates"),
        IosStdLibModuleDescriptor("kodra:media", PlatformCapability.MEDIA_PLAYBACK, "KodraMediaPlayer.swift", "AVFoundation", "AVPlayer audio/video playback wrapper"),
        IosStdLibModuleDescriptor("kodra:audio", PlatformCapability.MICROPHONE, "KodraAudioRecorder.swift", "AVFoundation", "AVAudioRecorder microphone capture wrapper"),
        IosStdLibModuleDescriptor("kodra:camera", PlatformCapability.CAMERA, "KodraCamera.swift", "AVFoundation", "AVCaptureSession camera preview/capture helper"),
        IosStdLibModuleDescriptor("kodra:bluetooth", PlatformCapability.BLUETOOTH, "KodraBluetooth.swift", "CoreBluetooth", "CBCentralManager BLE scanner wrapper"),
        IosStdLibModuleDescriptor("kodra:background", PlatformCapability.BACKGROUND_WORK, "KodraBackgroundTasks.swift", "BackgroundTasks", "BGTaskScheduler registration and scheduling")
    )

    fun generate(
        ir: IrApp,
        extraCapabilities: Set<PlatformCapability> = emptySet()
    ): Map<String, String> {
        val activeCaps = ir.requiredCapabilities.toSet() + extraCapabilities
        val out = linkedMapOf<String, String>()
        for (mod in CATALOG) {
            if (mod.capability in activeCaps) {
                out["Sources/App/StdLib/${mod.fileName}"] = renderModule(mod.id)
            }
        }
        return out
    }

    private fun renderModule(id: String): String = when (id) {
        "kodra:keychain" -> """
import Foundation
import Security

public enum KodraKeychain {
    public static func save(service: String, account: String, value: String) -> Bool {
        guard let data = value.data(using: .utf8) else { return false }
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
        SecItemDelete(query as CFDictionary)
        var addQuery = query
        addQuery[kSecValueData as String] = data
        return SecItemAdd(addQuery as CFDictionary, nil) == errSecSuccess
    }

    public static func read(service: String, account: String) -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: AnyObject?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess,
              let data = result as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    public static func delete(service: String, account: String) -> Bool {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
        return SecItemDelete(query as CFDictionary) == errSecSuccess
    }
}
""".trimIndent()

        "kodra:permissions" -> """
import Foundation
import AVFoundation
import CoreLocation
import UserNotifications

public enum KodraPermissions {
    public static func requestCamera(completion: @escaping (Bool) -> Void) {
        AVCaptureDevice.requestAccess(for: .video) { granted in
            DispatchQueue.main.async { completion(granted) }
        }
    }

    public static func requestMicrophone(completion: @escaping (Bool) -> Void) {
        AVCaptureDevice.requestAccess(for: .audio) { granted in
            DispatchQueue.main.async { completion(granted) }
        }
    }

    public static func requestNotifications(completion: @escaping (Bool) -> Void) {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .badge, .sound]) { granted, _ in
            DispatchQueue.main.async { completion(granted) }
        }
    }
}
""".trimIndent()

        "kodra:notifications" -> """
import Foundation
import UserNotifications

public enum KodraNotifications {
    public static func schedule(id: String, title: String, body: String, delaySeconds: TimeInterval = 1.0) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        let trigger = UNTimeIntervalNotificationTrigger(timeInterval: max(1.0, delaySeconds), repeats: false)
        let request = UNNotificationRequest(identifier: id, content: content, trigger: trigger)
        UNUserNotificationCenter.current().add(request, withCompletionHandler: nil)
    }

    public static func cancel(id: String) {
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: [id])
    }
}
""".trimIndent()

        "kodra:sqlite" -> """
import Foundation
import SQLite3

public final class KodraSQLite {
    private var db: OpaquePointer?

    public init?(path: String) {
        if sqlite3_open(path, &db) != SQLITE_OK {
            db = nil
            return nil
        }
    }

    deinit {
        if let db = db { sqlite3_close(db) }
    }

    public func execute(_ sql: String) -> Bool {
        guard let db = db else { return false }
        return sqlite3_exec(db, sql, nil, nil, nil) == SQLITE_OK
    }
}
""".trimIndent()

        "kodra:sensors" -> """
import Foundation
import CoreMotion

public final class KodraSensors {
    private let manager = CMMotionManager()

    public func startAccelerometer(interval: TimeInterval = 0.1, onSample: @escaping (Double, Double, Double) -> Void) {
        guard manager.isAccelerometerAvailable else { return }
        manager.accelerometerUpdateInterval = interval
        manager.startAccelerometerUpdates(to: .main) { data, _ in
            guard let acc = data?.acceleration else { return }
            onSample(acc.x, acc.y, acc.z)
        }
    }

    public func stop() {
        manager.stopAccelerometerUpdates()
    }
}
""".trimIndent()

        "kodra:location" -> """
import Foundation
import CoreLocation

public final class KodraLocation: NSObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var onUpdate: ((Double, Double) -> Void)?

    public override init() {
        super.init()
        manager.delegate = self
    }

    public func requestWhenInUse(onUpdate: @escaping (Double, Double) -> Void) {
        self.onUpdate = onUpdate
        manager.requestWhenInUseAuthorization()
        manager.startUpdatingLocation()
    }

    public func stop() {
        manager.stopUpdatingLocation()
    }

    public func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let loc = locations.last else { return }
        onUpdate?(loc.coordinate.latitude, loc.coordinate.longitude)
    }
}
""".trimIndent()

        "kodra:media" -> """
import Foundation
import AVFoundation

public final class KodraMediaPlayer {
    private var player: AVPlayer?

    public func play(urlString: String) {
        guard let url = URL(string: urlString) else { return }
        player = AVPlayer(url: url)
        player?.play()
    }

    public func pause() {
        player?.pause()
    }

    public func stop() {
        player?.pause()
        player = nil
    }
}
""".trimIndent()

        "kodra:audio" -> """
import Foundation
import AVFoundation

public final class KodraAudioRecorder {
    private var recorder: AVAudioRecorder?

    public func startRecording(to url: URL) throws {
        let settings: [String: Any] = [
            AVFormatIDKey: Int(kAudioFormatMPEG4AAC),
            AVSampleRateKey: 44100,
            AVNumberOfChannelsKey: 1,
            AVEncoderAudioQualityKey: AVAudioQuality.high.rawValue
        ]
        recorder = try AVAudioRecorder(url: url, settings: settings)
        recorder?.record()
    }

    public func stopRecording() {
        recorder?.stop()
        recorder = nil
    }
}
""".trimIndent()

        "kodra:camera" -> """
import Foundation
import AVFoundation

public final class KodraCamera {
    public let session = AVCaptureSession()

    public func configureBackCamera() throws {
        session.beginConfiguration()
        defer { session.commitConfiguration() }
        guard let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back) else {
            return
        }
        let input = try AVCaptureDeviceInput(device: device)
        if session.canAddInput(input) {
            session.addInput(input)
        }
    }

    public func start() {
        if !session.isRunning {
            DispatchQueue.global(qos: .userInitiated).async { [weak self] in
                self?.session.startRunning()
            }
        }
    }

    public func stop() {
        if session.isRunning { session.stopRunning() }
    }
}
""".trimIndent()

        "kodra:bluetooth" -> """
import Foundation
import CoreBluetooth

public final class KodraBluetooth: NSObject, CBCentralManagerDelegate {
    private var central: CBCentralManager?
    private var onDevice: ((String) -> Void)?

    public func startScan(onDevice: @escaping (String) -> Void) {
        self.onDevice = onDevice
        central = CBCentralManager(delegate: self, queue: nil)
    }

    public func stopScan() {
        central?.stopScan()
    }

    public func centralManagerDidUpdateState(_ central: CBCentralManager) {
        if central.state == .poweredOn {
            central.scanForPeripherals(withServices: nil, options: nil)
        }
    }

    public func centralManager(_ central: CBCentralManager, didDiscover peripheral: CBPeripheral, advertisementData: [String: Any], rssi RSSI: NSNumber) {
        if let name = peripheral.name { onDevice?(name) }
    }
}
""".trimIndent()

        "kodra:background" -> """
import Foundation
import BackgroundTasks

public enum KodraBackgroundTasks {
    public static func scheduleRefresh(identifier: String, earliestMinutesFromNow: Double = 15.0) throws {
        let request = BGAppRefreshTaskRequest(identifier: identifier)
        request.earliestBeginDate = Date(timeIntervalSinceNow: earliestMinutesFromNow * 60.0)
        try BGTaskScheduler.shared.submit(request)
    }
}
""".trimIndent()

        else -> "import Foundation\n"
    }
}
