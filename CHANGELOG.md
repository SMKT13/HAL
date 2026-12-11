# Changelog

## 0.9.0 (2026-12-11)
- Quality pass: fixed Android 7.x crash risk (java.time desugaring; 118 lint errors), TalkBack reads each label and value together, screen tests for all tabs and Settings.
- README user guide, PRIVACY.md, this changelog.

## 0.8.0
- Live prices from the Upstox Market Data Feed V3 WebSocket while the app is open, with reconnect.

## 0.7.0
- NSE official MCP as a backup price source ("NSE (delayed)").

## 0.6.0
- Password-protected backup and restore with preview, confirmation and audit entry.

## 0.5.1
- Gemini: retries when the model is busy (503/429), key check without using model capacity, change model.

## 0.5.0
- Ask Vimana: on-device answers from stored data, Standard and Deep Research, optional Gemini with portfolio consent.

## 0.4.0
- Upstox Analytics token: quotes, candles, option chain, fundamentals, news; 15-minute background refresh.

## 0.3.x
- Portfolio: trade plans, compliance, journal, performance, rollover, CSV import, hedge finder, stress test.

## 0.2.x
- Renamed to Vimana (package `in.smkt.vimana`), new logo, signed release; Analysis screen.

## 0.1
- Foundation: encrypted database, accounting engine, three-tab navigation.
