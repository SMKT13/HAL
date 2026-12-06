#!/usr/bin/env python3
"""Read-only compatibility audit for HAL Atlas schema-1 and Library Room schema-2.

Does not open the Android app, migrate, repair, export holdings, or print raw records.
Run only against a private *copy* of the app database, together with its WAL/SHM
if applicable. All database connections use SQLite mode=ro + query_only.
"""
import argparse
import datetime
import math
import hashlib
import json
import sqlite3
from pathlib import Path
from urllib.parse import quote

LEGACY = {"book", "recovery", "cache"}
ROOM = {"FoPositionEntity", "TradeLedgerEntity", "PriceAlertEntity", "CachedSnapshotEntity"}

def fingerprint(s):
    return hashlib.sha256(s.encode("utf-8")).hexdigest()

def _row_json(raw):
    value = json.loads(raw)
    if not isinstance(value, dict):
        raise ValueError("Expected JSON object")
    return value

def _economic_contract(item):
    """Match the on-device preview: economic fields, not JSON key order or UI metadata."""
    if not isinstance(item, dict):
        raise ValueError("Invalid position payload")
    fields = ("type", "expiry", "lots", "lotSize", "entry")
    if not all(k in item for k in fields):
        raise ValueError("Missing economic contract fields")
    result = {field: item[field] for field in fields}
    result["side"] = item.get("side", "BUY")
    if result["type"] not in ("FUT", "CE", "PE") or result["side"] not in ("BUY", "SELL"):
        raise ValueError("Invalid contract type or side")
    if datetime.date.fromisoformat(result["expiry"]).isoformat() != result["expiry"]:
        raise ValueError("Invalid expiry")
    for key, maximum in (("lots", 10000), ("lotSize", 100000)):
        val = result[key]
        if type(val) not in (int, float) or not math.isfinite(val) or not 1 <= val <= maximum or int(val) != val:
            raise ValueError("Invalid contract quantity")
    entry = result["entry"]
    if type(entry) not in (int, float) or not math.isfinite(entry) or entry < 0 or (result["type"] == "FUT" and entry == 0):
        raise ValueError("Invalid entry")
    if item["type"] != "FUT":
        if "strike" not in item:
            raise ValueError("Missing option strike")
        result["strike"] = item["strike"]
        if type(result["strike"]) not in (int, float) or not math.isfinite(result["strike"]) or result["strike"] <= 0:
            raise ValueError("Invalid strike")
    return result

def audit_database(path):
    db_path = Path(path).resolve(strict=True)
    if not db_path.is_file():
        raise ValueError("Not a regular SQLite file")
    uri = "file:" + quote(str(db_path)) + "?mode=ro"
    conn = sqlite3.connect(uri, uri=True)
    conn.execute("PRAGMA query_only=ON")
    report = {"schema": None, "status": "blocked", "counts": {}, "flags": [], "errors": []}
    try:
        conn.execute("BEGIN")  # One consistent read snapshot, including WAL-visible rows.
        if conn.execute("PRAGMA quick_check").fetchall() != [("ok",)]:
            report["errors"].append("sqlite_integrity_check_failed")
            return report
        version = conn.execute("PRAGMA user_version").fetchone()[0]
        report["schema"] = version
        tables = {row[0] for row in conn.execute("SELECT name FROM sqlite_master WHERE type='table'")}
        if version not in (1, 2):
            report["errors"].append("unsupported_database_version")
        if not LEGACY <= tables:
            report["errors"].append("missing_legacy_tables")
        book = {}
        if "book" in tables:
            try:
                row = conn.execute("SELECT payload,digest FROM book WHERE id=1").fetchone()
                if row:
                    raw, stored_digest = row
                    if fingerprint(raw) != stored_digest:
                        report["errors"].append("book_checksum_mismatch")
                    else:
                        book = _row_json(raw)
                        if book.get("version") != 4:
                            report["errors"].append("unsupported_book_document")
                        if not isinstance(book.get("legs"), list) or not isinstance(book.get("journal"), list):
                            report["errors"].append("invalid_book_arrays")
            except (sqlite3.Error, ValueError, TypeError, AttributeError, OverflowError, json.JSONDecodeError):
                report["errors"].append("unreadable_book")
        legacy_legs = book.get("legs", []) if isinstance(book.get("legs"), list) else []
        legacy_journal = book.get("journal", []) if isinstance(book.get("journal"), list) else []
        report["counts"]["legacy_legs"] = len(legacy_legs)
        report["counts"]["legacy_journal"] = len(legacy_journal)
        if version == 2:
            missing = sorted(ROOM - tables)
            if missing:
                report["errors"].append("missing_room_tables")
            else:
                try:
                    positions = conn.execute("SELECT id,payload FROM FoPositionEntity").fetchall()
                    ledgers = conn.execute("SELECT id,payload,gross,fees FROM TradeLedgerEntity").fetchall()
                    for table, field in [("FoPositionEntity", "room_positions"),
                                         ("TradeLedgerEntity", "room_ledger"),
                                         ("PriceAlertEntity", "room_alerts"),
                                         ("CachedSnapshotEntity", "room_cache")]:
                        report["counts"][field] = conn.execute('SELECT COUNT(*) FROM "' + table + '"').fetchone()[0]
                    before = {}
                    for p in legacy_legs:
                        ident = p.get("id")
                        if not isinstance(ident, str) or not ident or ident in before:
                            raise ValueError("Invalid legacy contract ID")
                        before[ident] = _economic_contract(p)
                    native_only, changed, seen = 0, 0, set()
                    for ident, raw in positions:
                        item = _row_json(raw)
                        if not isinstance(ident, str) or not ident or ident in seen or item.get("id", ident) != ident:
                            raise ValueError("Invalid native contract ID")
                        seen.add(ident)
                        contract = _economic_contract(item)
                        if ident not in before:
                            native_only += 1
                        elif contract != before[ident]:
                            changed += 1
                    legacy_only = len(before.keys() - seen)
                    report["counts"]["legacy_only_positions"] = legacy_only
                    report["counts"]["native_only_positions"] = native_only
                    report["counts"]["contract_differences"] = changed
                    gross_sum = fee_sum = 0
                    ledger_ids = set()
                    for ident, raw, gross, fees in ledgers:
                        if not isinstance(ident, str) or not ident or ident in ledger_ids or type(gross) is not int or type(fees) is not int or fees < 0:
                            raise ValueError("Invalid ledger row")
                        _row_json(raw)
                        ledger_ids.add(ident)
                        gross_sum += gross
                        fee_sum += fees
                        if not all(-(2**63) <= n < 2**63 for n in (gross_sum, fee_sum)):
                            raise ValueError("Ledger total overflow")
                    if not -(2**63) <= gross_sum - fee_sum < 2**63:
                        raise ValueError("Ledger net overflow")
                    native_journal = sum(1 for ident in ledger_ids if not ident.startswith(("journal/", "history/")) and ident != "opening")
                    report["counts"]["native_only_ledger"] = native_journal
                    if native_only or changed or legacy_only or native_journal:
                        report["flags"].append("native_records_need_reconciliation")
                except (sqlite3.Error, ValueError, TypeError, AttributeError, OverflowError, json.JSONDecodeError):
                    report["errors"].append("unreadable_room_records")
            if "room_master_table" not in tables:
                report["flags"].append("room_identity_missing")
            else:
                try:
                    identity = conn.execute("SELECT identity_hash FROM room_master_table WHERE id=42").fetchone()
                    if not identity or not identity[0]:
                        report["flags"].append("room_identity_missing")
                except sqlite3.Error:
                    report["flags"].append("room_identity_missing")
            report["flags"].append("room_v2_requires_migration_validation")
        if report["errors"]:
            report["status"] = "blocked"
        elif version == 1:
            report["status"] = "legacy_v1_readable"
        else:
            report["status"] = "room_v2_review_required"
        return report
    finally:
        conn.close()

def main():
    parser = argparse.ArgumentParser(description="Audit a private copy of the HAL app database (never mutates it).")
    parser.add_argument("--db", type=Path, required=True)
    args = parser.parse_args()
    try:
        result = audit_database(args.db)
    except (OSError, ValueError, sqlite3.Error):
        result = {"schema": None, "status": "blocked", "counts": {}, "flags": [], "errors": ["cannot_open_database"]}
    print(json.dumps(result, sort_keys=True, indent=2))
    return 0 if not result["errors"] else 2

if __name__ == "__main__":
    raise SystemExit(main())
