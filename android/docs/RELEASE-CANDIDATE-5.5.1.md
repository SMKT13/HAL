# HAL Atlas 5.5.1 unsigned candidate — consolidated main

Scope: legacy package `in.smkt.haldesk`, versionName 5.5.1, versionCode 62. The standalone `in.smkt.halatlas` application is separate.

Authoritative tested executable source: [ca03e4b1a30e7cf83e818db0f3e13fa942edda54](https://github.com/SMKT13/HAL/commit/ca03e4b1a30e7cf83e818db0f3e13fa942edda54); main post-merge CI [47656768818](https://github.com/SMKT13/HAL/actions/runs/47656768818) passed web and Android. PRs #47–64 merged. Tested tree 6bcb17dd289f1a2bb18ba16575adf6bf467fa31b is identical to PR #64 head.

Unsigned APK: 43,314,469 bytes; SHA-256 `ab75c17af57ac77e65627c3961ad1c93c2ad98c54dcd1732eda15a5e16bd1abd`. [CI archive and reports](https://github.com/SMKT13/HAL/actions/runs/47656768818/artifacts/15990747449) (temporary retention). Downloaded archive and APK hashes independently match reported values; ZIP CRC and packaged source-commit report verified. 565 JS, 71 synthetic bridge browser, and 195 native tests per debug/release configuration passed. Both lint checks and packaged audit passed. See RELEASE-EVIDENCE-5.5.1.md for scope and limitations.

This supersedes earlier unsigned candidates, not the existing signed installation. Do not uninstall or substitute a signer. Private populated v1/v2 rehearsal, original signing certificate and exact release-script acceptance, backed-up device upgrade, authenticated provider and accessibility acceptance are outstanding. Full financial interoperability and remaining approved feature gaps are not certified. No database, executable code or signing workflow changed in this documentation update.
