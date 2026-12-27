import Foundation
import Observation
import Darwin

@Observable
@MainActor
final class ServicesStore {

    // MARK: - State (mirrors useServicesStore.ts)

    private(set) var connections: [ServiceType: ServiceConnection] = [:]
    private(set) var isReady: Bool = false
    private(set) var reachability: [ServiceType: Bool?] = [:]  // nil = checking, true = up, false = down
    private(set) var pinging: [ServiceType: Bool] = [:]
    private(set) var isTailscaleConnected: Bool = false

    /// Every saved Portainer instance. The active one is `connections[.portainer]`.
    private(set) var portainerInstances: [ServiceConnection] = []

    var activePortainerInstanceId: String? { connections[.portainer]?.instanceId }

    /// Tracks last reachability check time to debounce rapid checks
    private var lastReachabilityCheck: Date?

    /// Periodic health check task (runs every 30 seconds while app is active)
    private var healthCheckTask: Task<Void, Never>?

    // MARK: - API Clients (one per service)

    let portainerClient = PortainerAPIClient()
    let piholeClient = PiHoleAPIClient()
    let beszelClient = BeszelAPIClient()
    let giteaClient = GiteaAPIClient()

    // MARK: - Computed

    var connectedCount: Int { connections.count }

    func isConnected(_ type: ServiceType) -> Bool { connections[type] != nil }

    func isReachable(_ type: ServiceType) -> Bool? {
        guard connections[type] != nil else { return nil }
        return reachability[type] ?? nil
    }

    func isPinging(_ type: ServiceType) -> Bool { pinging[type] ?? false }

    func connection(for type: ServiceType) -> ServiceConnection? { connections[type] }

    // MARK: - Init: listen for 401 notifications

    init() {
        NotificationCenter.default.addObserver(
            forName: .serviceUnauthorized,
            object: nil,
            queue: .main
        ) { [weak self] notification in
            if let serviceType = notification.userInfo?["serviceType"] as? ServiceType {
                Task { @MainActor in
                    self?.disconnectService(serviceType)
                }
            }
        }
    }

    // MARK: - Initialize (mirrors init() in useServicesStore.ts)

    func initialize() async {
        let saved = KeychainService.loadConnections()
        connections = saved

        // Portainer instances: migrate from the single-connection format if needed,
        // and make sure the active connection is always part of the list.
        var instances = KeychainService.loadPortainerInstances().filter { $0.type == .portainer }
        if let active = saved[.portainer] {
            if let idx = instances.firstIndex(where: { $0.instanceId == active.instanceId }) {
                instances[idx] = active
            } else {
                instances.insert(active, at: 0)
            }
        } else if let first = instances.first {
            // Instances exist but none is active: activate the first one.
            connections[.portainer] = first
        }
        portainerInstances = instances

        // Configure API clients
        for (type, conn) in connections {
            await configureClient(for: type, with: conn)
        }

        // Set initial reachability to nil (checking)
        for type in connections.keys {
            reachability[type] = nil
        }

        isReady = true

        // Fire-and-forget health checks
        Task {
            await checkAllReachability()
            await checkTailscale()
        }

        // Start periodic health checks (every 30 seconds)
        startPeriodicHealthChecks()
    }

    // MARK: - Connect (mirrors connectService)

    func connectService(_ connection: ServiceConnection) async {
        connections[connection.type] = connection
        if connection.type == .portainer {
            upsertPortainerInstance(connection)
        }
        await configureClient(for: connection.type, with: connection)
        KeychainService.saveConnections(connections)
        reachability[connection.type] = nil
        Task { await checkReachability(for: connection.type) }
    }

    // MARK: - Disconnect (mirrors disconnectService)

    /// For Portainer this removes only the active instance; if other instances
    /// are saved, the next one becomes active instead of disconnecting the service.
    func disconnectService(_ type: ServiceType) {
        if type == .portainer, let activeId = connections[.portainer]?.instanceId {
            portainerInstances.removeAll { $0.instanceId == activeId }
            KeychainService.savePortainerInstances(portainerInstances)

            if let next = portainerInstances.first {
                connections[.portainer] = next
                reachability[.portainer] = nil
                pinging.removeValue(forKey: .portainer)
                KeychainService.saveConnections(connections)
                Task {
                    // Skip if the active instance changed again in the meantime.
                    guard self.connections[.portainer]?.instanceId == next.instanceId else { return }
                    await self.configureClient(for: .portainer, with: next)
                    await self.checkReachability(for: .portainer)
                }
                return
            }
        }

        connections.removeValue(forKey: type)
        reachability.removeValue(forKey: type)
        pinging.removeValue(forKey: type)
        KeychainService.saveConnections(connections)
    }

    // MARK: - Portainer instances

    /// Makes the saved instance with this id the active Portainer connection.
    func switchPortainerInstance(_ id: String) async {
        guard let target = portainerInstances.first(where: { $0.instanceId == id }) else { return }
        guard connections[.portainer]?.instanceId != id else { return }

        connections[.portainer] = target
        await configureClient(for: .portainer, with: target)
        KeychainService.saveConnections(connections)
        reachability[.portainer] = nil
        Task { await checkReachability(for: .portainer) }
    }

    /// Removes a saved instance. If it was the active one, the first remaining
    /// instance becomes active; with none left, Portainer is disconnected.
    func removePortainerInstance(_ id: String) async {
        let wasActive = connections[.portainer]?.instanceId == id
        portainerInstances.removeAll { $0.instanceId == id }
        KeychainService.savePortainerInstances(portainerInstances)

        guard wasActive else { return }

        if let next = portainerInstances.first {
            connections[.portainer] = next
            await configureClient(for: .portainer, with: next)
            KeychainService.saveConnections(connections)
            reachability[.portainer] = nil
            Task { await checkReachability(for: .portainer) }
        } else {
            connections.removeValue(forKey: .portainer)
            reachability.removeValue(forKey: .portainer)
            pinging.removeValue(forKey: .portainer)
            KeychainService.saveConnections(connections)
        }
    }

    /// Sets (or clears, when empty) the fallback URL of any saved instance, active or not.
    func updatePortainerInstanceFallback(_ id: String, fallbackUrl: String) async {
        guard var instance = portainerInstances.first(where: { $0.instanceId == id }) else { return }
        instance.fallbackUrl = fallbackUrl.isEmpty ? nil : fallbackUrl
        upsertPortainerInstance(instance)

        if connections[.portainer]?.instanceId == id {
            connections[.portainer] = instance
            await configureClient(for: .portainer, with: instance)
            KeychainService.saveConnections(connections)
        }
    }

    private func upsertPortainerInstance(_ connection: ServiceConnection) {
        if let idx = portainerInstances.firstIndex(where: { $0.instanceId == connection.instanceId }) {
            portainerInstances[idx] = connection
        } else {
            portainerInstances.append(connection)
        }
        KeychainService.savePortainerInstances(portainerInstances)
    }

    // MARK: - Update fallback URL

    func updateFallbackURL(for type: ServiceType, fallbackUrl: String) async {
        guard var conn = connections[type] else { return }
        // Mutate in place so instanceId and name are preserved.
        conn.fallbackUrl = fallbackUrl.isEmpty ? nil : fallbackUrl
        connections[type] = conn
        if type == .portainer {
            upsertPortainerInstance(conn)
        }
        await configureClient(for: type, with: conn)
        KeychainService.saveConnections(connections)
    }

    // MARK: - Reachability

    func checkReachability(for type: ServiceType) async {
        pinging[type] = true
        reachability[type] = nil
        defer { pinging[type] = false }

        let ok: Bool
        switch type {
        case .portainer: ok = await portainerClient.ping()
        case .pihole:    ok = await piholeClient.ping()
        case .beszel:    ok = await beszelClient.ping()
        case .gitea:     ok = await giteaClient.ping()
        }

        reachability[type] = ok
    }

    func checkAllReachability() async {
        // Debounce: don't check if we already checked within last 5 seconds
        if let last = lastReachabilityCheck, Date().timeIntervalSince(last) < 5 {
            return
        }
        lastReachabilityCheck = Date()

        let types = Array(connections.keys)
        guard !types.isEmpty else { return }

        await withTaskGroup(of: Void.self) { group in
            for type in types {
                group.addTask { await self.checkReachability(for: type) }
            }
        }
        await checkTailscale()
    }

    func checkTailscale() async {
        var addrs: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&addrs) == 0, let first = addrs else {
            isTailscaleConnected = false
            return
        }
        defer { freeifaddrs(first) }

        var cursor: UnsafeMutablePointer<ifaddrs>? = first
        var found = false
        while let addr = cursor {
            if let sa = addr.pointee.ifa_addr, sa.pointee.sa_family == UInt8(AF_INET) {
                var hostname = [CChar](repeating: 0, count: Int(NI_MAXHOST))
                getnameinfo(sa, socklen_t(sa.pointee.sa_len), &hostname, socklen_t(hostname.count), nil, 0, NI_NUMERICHOST)
                let ip = String(cString: hostname)
                if ip.hasPrefix("100.") {
                    found = true
                    break
                }
            }
            cursor = addr.pointee.ifa_next
        }
        isTailscaleConnected = found
    }

    // MARK: - Periodic Health Checks

    /// Start periodic health checks that run every 30 seconds.
    /// Lightweight — only sends ping requests (3-second timeout each).
    /// Automatically detects when services go offline (e.g., leaving home network).
    func startPeriodicHealthChecks() {
        healthCheckTask?.cancel()
        healthCheckTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(180))
                guard !Task.isCancelled else { break }
                await self?.checkAllReachability()
            }
        }
    }

    /// Stop periodic health checks (e.g., when app goes to background).
    func stopPeriodicHealthChecks() {
        healthCheckTask?.cancel()
        healthCheckTask = nil
    }

    // MARK: - Private: configure clients

    private func configureClient(for type: ServiceType, with conn: ServiceConnection) async {
        switch type {
        case .portainer:
            if let apiKey = conn.apiKey, !apiKey.isEmpty {
                await portainerClient.configureWithApiKey(url: conn.url, apiKey: apiKey, fallbackUrl: conn.fallbackUrl)
            } else {
                await portainerClient.configure(url: conn.url, jwt: conn.token, fallbackUrl: conn.fallbackUrl)
            }
        case .pihole:
            await piholeClient.configure(url: conn.url, sid: conn.token, fallbackUrl: conn.fallbackUrl)
        case .beszel:
            await beszelClient.configure(url: conn.url, token: conn.token, fallbackUrl: conn.fallbackUrl)
        case .gitea:
            await giteaClient.configure(url: conn.url, token: conn.token, fallbackUrl: conn.fallbackUrl)
        }
    }
}
