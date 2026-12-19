# Phase 2 — Calculator Engine and Secret PIN Access

## Calculator engine
- Uses a bounded expression parser rather than evaluating arbitrary code.
- Supports addition, subtraction, multiplication, division, unary signs, decimals and postfix percentages.
- Uses Java BigDecimal with DECIMAL128 arithmetic to avoid common floating-point display errors.
- Rejects malformed/incomplete expressions, division by zero and expressions longer than 128 characters.
- Keeps a small in-memory recent-calculation hint.

## Private PIN access
- First use requires a 4–6 digit PIN and a matching confirmation entry.
- Subsequent access checks the entered PIN against a salted PBKDF2-HMAC-SHA256 hash.
- The original PIN is never stored.
- Comparison uses MessageDigest.isEqual.
- Five incorrect attempts trigger a temporary 30-second lockout.
- Leaving the app foreground returns the UI to the calculator, requiring PIN entry again.
- Android backup is disabled in the app manifest.

## Security boundary
This phase implements the app entry gate only. It does not yet encrypt photos, videos or documents, and it does not provide biometric unlock or Keystore-backed media keys. Those are separate security/vault phases. A PIN gate must not be described as file encryption.
