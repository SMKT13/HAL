# Stage 3: focused financial parity and WebView security checks

This patch prevents the web viewer from valuing expired unreconciled contracts or zero manual futures marks. Old records remain loadable for reconciliation; new zero futures marks are rejected in the editor. Explicit clock parameters make historical test fixtures repeatable. Android file-URL access prohibitions and legacy URL navigation interception are restored. Both active legacy feature branches have separate CI enabled; neither is merged into main.

Synthetic fixtures compare three payoff implementations and both ledgers for manual marks, same-expiry payoff, realised close, recorded fees, cash settlement separation, missing/expired marks and expiry quantity gaps. This is focused parity, not a claim that live quote matching, Greeks, hedge models, or all historical data formats are identical. The existing web 15:30 expiry cutoff remains unchanged; Android's date-dependent cutoff differs and needs verified exchange calendar review. The web and Android apps remain separate stores.

Acceptance: passing full CI on this branch, passing feature branch CI, and independent live-provider/physical-device tests where credentials and equipment are available. No signing or migration gates are bypassed.
