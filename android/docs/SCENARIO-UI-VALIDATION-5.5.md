# 5.5 scenario acceptance evidence

Run 47488756646 verified 523 JavaScript tests, native AI checks and 22 consecutive browser cases, including encrypted backup decryption and incorrect-password rejection, previous-book recovery, destructive replacement safeguards and REST multi-leg accounting. The next assertion incorrectly searched the whole Portfolio page for absence of the current P&L, even though the simplified UI intentionally keeps that summary visible alongside a separate hypothetical stress-test result.

The revised test targets only the scenario output: reject a horizon past an open leg's expiry, retain a zero hypothetical spot, independently verify the 50 futures model price from the observed constant basis, discounted-strike put model, per-leg and basket P&L, and unchanged current P&L and saved book. Numerical tolerance allows small differences from real elapsed browser execution time; no finance engine or UI behavior is altered. Full CI remains required.
