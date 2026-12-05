# HAL normal-session expiry clock validation

NSE/FAOP/74467 (29 May 2026) extended normal equity derivatives trading to 15:40 IST from 3 August 2026. NSE CAS reference: https://betanseapi.nseindia.com/static/products-services/closing-auction-session

NSE/FAOP/77356 (6 November 2026), clarified by the official CAS 2.0 FAQ questions 13–15, extends normal single-stock derivatives sessions to 15:45 IST from 7 December 2026, including expiry days. Index derivatives expiring on that day are different. Reference: https://nsearchives.nseindia.com/web/mediaattachment/2026-11/FAQs_for_CM_and_FO_FOR_CAS_2.0_20261109152618.pdf

HAL is a single-stock future/option underlying. The web expiry cutoff now matches the existing Android date-based normal-session rule. Boundary regressions cover both engines before/after the cutoff. Test dates near transition boundaries exercise the clock rule, not proof that those dates are valid listed expiries. Always use actual listed contract expiry dates, verify special-session circulars separately, and never treat the expiry clock as broker exercise, funding or settlement deadlines. No actual trading data or orders are used.
