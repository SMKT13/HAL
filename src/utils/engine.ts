// Share the authoritative historical ledger with Android. Other desktop
// analytics retain their current interface until explicit parity coverage.
import "../../android/app/src/main/assets/history5.js";
import "../../web-engine/core.js";
import "../../web-engine/analytics.js";
import "../../web-engine/hedge.js";
export const C = (globalThis as any).HALCore;
export const A = (globalThis as any).HALAnalytics;
export const H = (globalThis as any).HALHedge;
