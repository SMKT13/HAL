// Share the authoritative historical ledger with Android. Other desktop
// analytics retain their current interface until explicit parity coverage.
import "../../android/app/src/main/assets/history5.js";
import "../../android/app/src/main/assets/engine4.js";
import "../../android/app/src/main/assets/risk5.js";
import "../../android/app/src/main/assets/portable55.js";
import "../../web-engine/core.js";
import "../../web-engine/analytics.js";
import "../../web-engine/hedge.js";
export const C = (globalThis as any).HALCore;
export const A = (globalThis as any).HALAnalytics;
export const H = (globalThis as any).HALHedge;

export const AndroidBook = (globalThis as any).HAL4Engine;
export const Portable = (globalThis as any).HALPortable;
export const History = (globalThis as any).HAL5History;

export const SignedRisk = (globalThis as any).HAL5Risk;
