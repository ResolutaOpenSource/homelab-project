import Foundation

struct ServiceConnection: Codable, Identifiable, Equatable {
    var id: String { type.rawValue }
    let type: ServiceType
    var url: String
    var token: String
    var username: String?
    var apiKey: String?
    var fallbackUrl: String?
    /// Distinguishes several saved instances of the same service (used by Portainer).
    var instanceId: String
    /// Optional user-given label for the instance.
    var name: String?

    static let defaultInstanceId = "default"

    private enum CodingKeys: String, CodingKey {
        case type, url, token, username, apiKey, fallbackUrl, instanceId, name
    }

    init(
        type: ServiceType,
        url: String,
        token: String = "",
        username: String? = nil,
        apiKey: String? = nil,
        fallbackUrl: String? = nil,
        instanceId: String = ServiceConnection.defaultInstanceId,
        name: String? = nil
    ) {
        self.type = type
        self.url = url.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: "/+$", with: "", options: .regularExpression)
        self.token = token
        self.username = username
        self.apiKey = apiKey
        self.fallbackUrl = fallbackUrl?.isEmpty == true ? nil : fallbackUrl
        self.instanceId = instanceId.isEmpty ? ServiceConnection.defaultInstanceId : instanceId
        let trimmedName = name?.trimmingCharacters(in: .whitespaces)
        self.name = trimmedName?.isEmpty == true ? nil : trimmedName
    }

    /// Custom decoding so connections saved before multi-instance support
    /// (no `instanceId` / `name`) still load.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.init(
            type: try c.decode(ServiceType.self, forKey: .type),
            url: try c.decode(String.self, forKey: .url),
            token: try c.decodeIfPresent(String.self, forKey: .token) ?? "",
            username: try c.decodeIfPresent(String.self, forKey: .username),
            apiKey: try c.decodeIfPresent(String.self, forKey: .apiKey),
            fallbackUrl: try c.decodeIfPresent(String.self, forKey: .fallbackUrl),
            instanceId: try c.decodeIfPresent(String.self, forKey: .instanceId) ?? ServiceConnection.defaultInstanceId,
            name: try c.decodeIfPresent(String.self, forKey: .name)
        )
    }

    /// Label shown in instance pickers: the name if set, otherwise the URL host.
    var displayLabel: String {
        if let name, !name.isEmpty { return name }
        if let host = URLComponents(string: url)?.host, !host.isEmpty { return host }
        return url
    }
}
