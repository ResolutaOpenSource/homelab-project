import XCTest
@testable import Homelab

@MainActor
final class ServicesStoreTests: XCTestCase {

    // MARK: - Initial State

    func testInitialState() {
        let store = ServicesStore()
        XCTAssertEqual(store.connectedCount, 0)
        XCTAssertFalse(store.isReady)
        XCTAssertFalse(store.isConnected(.portainer))
        XCTAssertFalse(store.isConnected(.pihole))
        XCTAssertFalse(store.isConnected(.beszel))
        XCTAssertFalse(store.isConnected(.gitea))
        XCTAssertNil(store.isReachable(.portainer))
    }

    // MARK: - Connect / Disconnect

    func testConnectService() async {
        let store = ServicesStore()
        let conn = ServiceConnection(type: .portainer, url: "https://portainer.local", token: "jwt123")

        await store.connectService(conn)

        XCTAssertTrue(store.isConnected(.portainer))
        XCTAssertEqual(store.connectedCount, 1)
        XCTAssertNotNil(store.connection(for: .portainer))
        XCTAssertEqual(store.connection(for: .portainer)?.url, "https://portainer.local")
    }

    func testDisconnectService() async {
        let store = ServicesStore()
        let conn = ServiceConnection(type: .pihole, url: "https://pihole.local", token: "sid123")

        await store.connectService(conn)
        XCTAssertTrue(store.isConnected(.pihole))

        store.disconnectService(.pihole)
        XCTAssertFalse(store.isConnected(.pihole))
        XCTAssertEqual(store.connectedCount, 0)
        XCTAssertNil(store.connection(for: .pihole))
    }

    func testConnectMultipleServices() async {
        let store = ServicesStore()

        await store.connectService(ServiceConnection(type: .portainer, url: "https://p.local", token: "t1"))
        await store.connectService(ServiceConnection(type: .pihole, url: "https://ph.local", token: "t2"))
        await store.connectService(ServiceConnection(type: .beszel, url: "https://b.local", token: "t3"))

        XCTAssertEqual(store.connectedCount, 3)
        XCTAssertTrue(store.isConnected(.portainer))
        XCTAssertTrue(store.isConnected(.pihole))
        XCTAssertTrue(store.isConnected(.beszel))
        XCTAssertFalse(store.isConnected(.gitea))
    }

    // MARK: - Reachability

    func testReachabilityNilWhenNotConnected() {
        let store = ServicesStore()
        XCTAssertNil(store.isReachable(.portainer))
    }

    func testIsPingingDefault() {
        let store = ServicesStore()
        XCTAssertFalse(store.isPinging(.portainer))
        XCTAssertFalse(store.isPinging(.pihole))
    }

    // MARK: - Update Fallback URL

    func testUpdateFallbackURL() async {
        let store = ServicesStore()
        let conn = ServiceConnection(type: .gitea, url: "https://gitea.local", token: "tok")

        await store.connectService(conn)
        XCTAssertNil(store.connection(for: .gitea)?.fallbackUrl)

        await store.updateFallbackURL(for: .gitea, fallbackUrl: "https://gitea.backup")
        XCTAssertEqual(store.connection(for: .gitea)?.fallbackUrl, "https://gitea.backup")

        // Empty string should clear fallback
        await store.updateFallbackURL(for: .gitea, fallbackUrl: "")
        XCTAssertNil(store.connection(for: .gitea)?.fallbackUrl)
    }

    func testUpdateFallbackURLPreservesPortainerInstance() async {
        let store = ServicesStore()
        await store.connectService(ServiceConnection(type: .portainer, url: "https://p1.local", apiKey: "k1", instanceId: "a", name: "Home"))

        await store.updateFallbackURL(for: .portainer, fallbackUrl: "https://p1.example.com")

        XCTAssertEqual(store.connection(for: .portainer)?.instanceId, "a")
        XCTAssertEqual(store.connection(for: .portainer)?.name, "Home")
        XCTAssertEqual(store.portainerInstances.count, 1)
        XCTAssertEqual(store.portainerInstances.first?.fallbackUrl, "https://p1.example.com")
    }

    // MARK: - Portainer instances

    func testAddPortainerInstances() async {
        let store = ServicesStore()
        await store.connectService(ServiceConnection(type: .portainer, url: "https://p1.local", apiKey: "k1", instanceId: "a", name: "Home"))
        await store.connectService(ServiceConnection(type: .portainer, url: "https://p2.example.com", apiKey: "k2", instanceId: "b", name: "VPS"))

        XCTAssertEqual(store.portainerInstances.count, 2)
        // The most recently added instance becomes active
        XCTAssertEqual(store.activePortainerInstanceId, "b")
        XCTAssertEqual(store.connection(for: .portainer)?.url, "https://p2.example.com")
        // Still counts as one connected service
        XCTAssertEqual(store.connectedCount, 1)
    }

    func testConnectSameInstanceIdUpdatesInsteadOfDuplicating() async {
        let store = ServicesStore()
        await store.connectService(ServiceConnection(type: .portainer, url: "https://p1.local", apiKey: "old", instanceId: "a"))
        await store.connectService(ServiceConnection(type: .portainer, url: "https://p1.local", apiKey: "new", instanceId: "a"))

        XCTAssertEqual(store.portainerInstances.count, 1)
        XCTAssertEqual(store.portainerInstances.first?.apiKey, "new")
    }

    func testSwitchPortainerInstance() async {
        let store = ServicesStore()
        await store.connectService(ServiceConnection(type: .portainer, url: "https://p1.local", apiKey: "k1", instanceId: "a"))
        await store.connectService(ServiceConnection(type: .portainer, url: "https://p2.example.com", apiKey: "k2", instanceId: "b"))

        await store.switchPortainerInstance("a")
        XCTAssertEqual(store.activePortainerInstanceId, "a")
        XCTAssertEqual(store.connection(for: .portainer)?.url, "https://p1.local")
        XCTAssertEqual(store.portainerInstances.count, 2)

        // Unknown id is ignored
        await store.switchPortainerInstance("missing")
        XCTAssertEqual(store.activePortainerInstanceId, "a")
    }

    func testRemovePortainerInstance() async {
        let store = ServicesStore()
        await store.connectService(ServiceConnection(type: .portainer, url: "https://p1.local", apiKey: "k1", instanceId: "a"))
        await store.connectService(ServiceConnection(type: .portainer, url: "https://p2.example.com", apiKey: "k2", instanceId: "b"))

        // Removing an inactive instance keeps the active one
        await store.removePortainerInstance("a")
        XCTAssertEqual(store.portainerInstances.count, 1)
        XCTAssertEqual(store.activePortainerInstanceId, "b")

        // Removing the last instance disconnects Portainer
        await store.removePortainerInstance("b")
        XCTAssertTrue(store.portainerInstances.isEmpty)
        XCTAssertFalse(store.isConnected(.portainer))
    }

    func testRemoveActivePortainerInstancePromotesNext() async {
        let store = ServicesStore()
        await store.connectService(ServiceConnection(type: .portainer, url: "https://p1.local", apiKey: "k1", instanceId: "a"))
        await store.connectService(ServiceConnection(type: .portainer, url: "https://p2.example.com", apiKey: "k2", instanceId: "b"))

        await store.removePortainerInstance("b")
        XCTAssertTrue(store.isConnected(.portainer))
        XCTAssertEqual(store.activePortainerInstanceId, "a")
    }

    func testDisconnectPortainerPromotesNextInstance() async {
        let store = ServicesStore()
        await store.connectService(ServiceConnection(type: .portainer, url: "https://p1.local", apiKey: "k1", instanceId: "a"))
        await store.connectService(ServiceConnection(type: .portainer, url: "https://p2.example.com", apiKey: "k2", instanceId: "b"))

        store.disconnectService(.portainer)
        XCTAssertTrue(store.isConnected(.portainer))
        XCTAssertEqual(store.activePortainerInstanceId, "a")
        XCTAssertEqual(store.portainerInstances.count, 1)

        store.disconnectService(.portainer)
        XCTAssertFalse(store.isConnected(.portainer))
        XCTAssertTrue(store.portainerInstances.isEmpty)
    }

    // MARK: - ServiceType

    func testServiceTypeAllCases() {
        XCTAssertEqual(ServiceType.allCases.count, 4)
        XCTAssertTrue(ServiceType.allCases.contains(.portainer))
        XCTAssertTrue(ServiceType.allCases.contains(.pihole))
        XCTAssertTrue(ServiceType.allCases.contains(.beszel))
        XCTAssertTrue(ServiceType.allCases.contains(.gitea))
    }

    // MARK: - ServiceConnection

    func testServiceConnectionURLCleaning() {
        let conn = ServiceConnection(type: .portainer, url: "  https://portainer.local///  ", token: "t")
        XCTAssertEqual(conn.url, "https://portainer.local")
    }

    func testServiceConnectionEmptyFallback() {
        let conn1 = ServiceConnection(type: .pihole, url: "https://pi.local", token: "t", fallbackUrl: "")
        XCTAssertNil(conn1.fallbackUrl)

        let conn2 = ServiceConnection(type: .pihole, url: "https://pi.local", token: "t", fallbackUrl: nil)
        XCTAssertNil(conn2.fallbackUrl)

        let conn3 = ServiceConnection(type: .pihole, url: "https://pi.local", token: "t", fallbackUrl: "https://backup")
        XCTAssertEqual(conn3.fallbackUrl, "https://backup")
    }

    func testServiceConnectionDecodesLegacyJSONWithoutInstanceId() throws {
        let json = #"{"type":"portainer","url":"https://portainer.local","token":"","apiKey":"key"}"#
        let conn = try JSONDecoder().decode(ServiceConnection.self, from: Data(json.utf8))

        XCTAssertEqual(conn.instanceId, "default")
        XCTAssertNil(conn.name)
        XCTAssertEqual(conn.apiKey, "key")
        XCTAssertEqual(conn.url, "https://portainer.local")
    }

    func testServiceConnectionRoundTripKeepsInstanceFields() throws {
        let conn = ServiceConnection(type: .portainer, url: "https://vps.example.com", apiKey: "k", instanceId: "abc", name: "VPS")
        let data = try JSONEncoder().encode(conn)
        let decoded = try JSONDecoder().decode(ServiceConnection.self, from: data)

        XCTAssertEqual(decoded, conn)
        XCTAssertEqual(decoded.displayLabel, "VPS")
    }

    func testServiceConnectionDisplayLabelFallsBackToHost() {
        let conn = ServiceConnection(type: .portainer, url: "https://vps.example.com:9443", apiKey: "k")
        XCTAssertEqual(conn.displayLabel, "vps.example.com")
    }
}
