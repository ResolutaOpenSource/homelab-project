# RackPocket

An Android dashboard for self-hosted services. Each saved connection is one unit in your rack, with a status light and a one-line summary; tap it to open the service.

## Services

| Service   | Sign-in                | What you get                                                        |
|-----------|------------------------|---------------------------------------------------------------------|
| Portainer | API access token       | Environments, containers (start, stop, restart), logs, stacks       |
| Pi-hole   | Password or API token  | Blocking on/off with timers, daily statistics, top domains, clients |
| Beszel    | E-mail and password    | Systems with CPU, memory and disk, one-hour history                 |
| Gitea     | Personal access token  | Repositories, files, commits, issues, pull requests                 |
| Jellyfin  | User name and password | Who is watching, library totals, browsing, recently added           |

You can save any number of connections of the same kind, each with an optional second address that is tried when the first one cannot be reached.

## How it is built

- Kotlin and Jetpack Compose (Material 3), single activity.
- `core/` holds the model, the encrypted profile store (AES-GCM, key in the Android Keystore) and a small HTTP helper on OkHttp.
- Each service lives in `svc/<name>/` and implements the `Connector` interface: its sign-in fields, a sign-in check, a summary for the home screen and its own Compose screen. Adding a service means adding one folder and one line in `Connectors.kt`.
- Languages: English and Brazilian Portuguese.

## Building

Requires JDK 17+ and the Android SDK (platform 36).

```
./gradlew :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`.
