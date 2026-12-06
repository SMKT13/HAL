# HAL Atlas 5.3 — isolated migration rehearsal

From android/ with Python 3:

    python -m unittest discover -s tests -p 'test_*.py' -v
    python tests/rehearse_room_v2.py --db /secure/offline-copy/haldesk_book.db

Provide a consistent PRIVATE copy of the schema-1 SQLite database together with applicable WAL/SHM companions. The rehearsal makes a memory-only clone and projects Library 5.1.24 Room-v2 mirror tables without changing the source. Output is summary counts and states only.

Seven independent synthetic tests exercise successful copying, checksum rejection, version-2 refusal, missing book records, duplicate contract IDs, excluded close records and rounding. They do NOT prove production Room migration, Room identity hashes, Android compatibility, signing or physical-device upgrade.

Do not upload user account data or signing credentials to GitHub. Main stays unchanged until explicitly approved.

## 5.5.1 private preflight
Run `python tests/audit_book_compat.py --db /secure/offline-copy/haldesk_book.db` on each retained schema-1 and schema-2 copy. The audit uses one read transaction, checks SQLite integrity, flags missing legacy mirror contracts, invalid native IDs/economic fields, invalid paise storage and arithmetic overflow. The schema-1 projection now validates and reads its single in-memory snapshot instead of mixing live reads with a later backup. Neither result authorizes signing; a readable schema-2 report always requires reconciliation and real migration validation. Do not share private copies or their financial totals in CI.
