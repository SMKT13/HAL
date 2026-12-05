# HAL Atlas 5.5.0 UI acceptance reconciliation

The simplified branch has Analysis, Portfolio and Ask Atlas as its three primary tabs. The inherited browser regression suite previously stopped at the obsolete five-tab startup assertion. The new startup test verifies actual public navigation, expanded/collapsed disclosures, local-only AI and absence of portfolio mutation or provider calls. Common navigation uses visible UI controls. AI evidence is explicitly expanded before reading the evidence map.

The inherited regression cases remain in the suite. Unmapped legacy routes fail explicitly rather than being silently skipped. In particular, the older performance, comparison, Options Lab, backtest and pattern-scanner cases need a reviewed mapping or an approved scope/coverage decision. The new smoke test is not a replacement for the full approved 5.5 acceptance matrix. No runtime feature was removed or reintroduced by this patch.

Keep the signing block until the legacy and Room v2 upgrade rehearsals pass. This is browser testing with a synthetic bridge, not real-device validation.
