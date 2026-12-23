# Vimana privacy and security

Vimana is a single-user app. It has no server, no account and no analytics or crash reporting.

## Stored on the phone

| Data | Protection |
|---|---|
| Transactions, plans, journal, audit log, market data, Ask history | SQLCipher-encrypted database; key wrapped by an Android Keystore key |
| Upstox token, Gemini key | AES-GCM with an Android Keystore key, in no-backup storage |
| Settings | App-private DataStore |

Android cloud backup is disabled (`allowBackup=false`), so nothing is copied to Google Drive automatically. Use **Settings → Backup and restore** for your own encrypted backup file (PBKDF2-SHA256, 310,000 iterations → AES-256-GCM). Backups never contain the Upstox token or Gemini key.

## What leaves the phone

| Destination | What is sent | When |
|---|---|---|
| Upstox (`api.upstox.com`) | Your Analytics token and requests for HAL, Nifty and VIX market data | Refresh, live feed |
| NSE (`mcp.nseindia.in`) | Requests for HAL, Nifty and VIX prices; no personal data | Only when Upstox fails or no token is saved |
| Google Gemini | Your question and the market data relevant to it | Only if you add a key and turn Gemini on |
| Google Gemini (news sorting) | HAL news headlines only; never positions or your questions | Only if you turn on **Settings → Sort HAL news with Gemini** (off by default) |
| Google Gemini (portfolio) | Positions, P&L, hedge and plan figures | Only if you allow it: per question ("Share this time") or with the Settings switch. Answers that used your portfolio are marked. |

Tokens and keys are sent only in request headers to their own service and are never logged.

## Home screen widget

The widget shows the stored HAL price, its change and when it was stored. Your P&L and loss left appear on it only if you turn on **Settings → Show my P&L on the home screen widget** (off by default); anyone who can see your home screen can then read them. The widget never fetches data itself.

## App lock

**Settings → App lock** (off by default) asks for your fingerprint or phone PIN when Vimana opens and after 1 minute away. Android does the check; Vimana only learns whether it passed. It hides the screens. Alerts and the home screen widget still show. Stored data is encrypted whether or not the lock is on.

## Permissions

`INTERNET` and `ACCESS_NETWORK_STATE`; `POST_NOTIFICATIONS`, for alerts; and `USE_BIOMETRIC`, only for the optional app lock. Cleartext (non-HTTPS) traffic is blocked.

## Trading

Vimana has no order code paths. The Upstox client can only make GET requests, and the live feed only sends a subscription request.
