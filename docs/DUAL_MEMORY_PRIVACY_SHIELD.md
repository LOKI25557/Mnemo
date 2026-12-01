# Mnemo Dual-Memory & Privacy Shield Architecture

## 1. Two Isolated Encrypted Databases
| Tier | Database & Key Alias | Purpose | Cloud Eligibility |
|---|---|---|---|
| **Temporary General Memory** | `mnemo_local.db` (Room v3, `DEFAULT_KEY_ALIAS`) | Explicitly approved non-confidential notes & public info; retention-managed (`7d` default) | `DisabledCloudArchiveRepository` (*"Not configured — coming in a future update."*). Records remain `LOCAL_ONLY`, `NOT_APPROVED`, or `PENDING_SYNC`; never marked `SYNCED`. |
| **Private Memory Vault** | `mnemo_private_vault.db` (`PRIVATE_VAULT_KEY_ALIAS`) | Confidential conversations, financial/medical data, emails, contacts, private notes | Architecturally never cloud-eligible; no dependency from cloud archive layer; excluded from backups; locked via `VaultLockManager` + `BiometricPrompt`. |

## 2. `MnemoPrivacyShield` Classification & Actions
- **`CRITICAL` (`PrivacyAction.DISCARD_SECRET`)**: OTPs, verification codes, passwords, PINs/MPINs, CVVs, bearer/API tokens, recovery codes, temp auth URLs, Luhn-valid cards. Discarded prior to DB persistence, indexing, embeddings, or logs; returns direct redirection to original app.
- **`CONFIDENTIAL` / `GENERAL_PRIVATE` (`PrivacyAction.STORE_PRIVATE_VAULT`)**: Banking/medical keywords, PAN/IFSC/IBAN/Aadhaar patterns, high-risk source packages, contacts/calls/emails, and user-marked private records.
- **Prompt Injection Neutralization**: `sanitizeUntrustedRetrievedText` strips adversarial directives embedded in external emails, documents, or notifications.
- **Taint Propagation**: Combined summaries inherit `SensitivityLevel.maxSeverity(...)`, preventing accidental promotion into General Memory or outbound AI prompts.
