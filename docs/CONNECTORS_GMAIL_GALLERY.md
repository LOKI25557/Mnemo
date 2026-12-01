# Mnemo Connectors: Relationships, Safe Calling, Gmail, Gallery, Apps & Calendar

## 1. Relationship Mapping & Safe Calling
- `RelationshipMappingRepository` + `ContactNameMatcher` distinguish Indian family/relationship aliases cleanly: `Mom/Mum/Amma/Mother`, `Dad/Papa/Appa/Father`, and separate grandfather `Dadu`.
- `CallContactTool` resolves matching contacts and prepares `Intent.ACTION_DIAL` (`tel:...`) to prefill the system dialer safely. If a contact holds multiple numbers or ambiguous candidates exist, Mnemo prompts for confirmation instead of blind `ACTION_CALL`.

## 2. Read-Only Gmail (Hybrid Flavor Only)
- Implemented in `app/src/hybrid/.../gmail/` (`GmailOAuthManager`, `GmailOAuthCallbackActivity`, `AndroidGmailConnector`) using Authorization Code + PKCE (`gmail.readonly` scope) with Keystore-protected token storage (`GMAIL_OAUTH_KEY_ALIAS`).
- Strictly disabled in `offline` builds via `OfflineUnavailableEmailConnector`.
- Users configure their Google Cloud OAuth 2.0 Client ID in `Data Sources -> Gmail (Read-Only)`.

## 3. Gallery, Apps, Calendar & Notifications
- **Gallery (`AndroidMediaConnector` + `FindPhotosTool`)**: Queries Android `MediaStore` images/video albums locally using lazy `content://` thumbnails (`READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_MEDIA_VISUAL_USER_SELECTED`).
- **Calendar (`CreateCalendarEventTool` + `UpcomingEventsTool`)**: Supports exact calendar-month date boundaries (`RelativeDateParser`), duplicate guards, all-day birthdays, yearly `RRULE`, and `ACTION_INSERT` fallback.
- **Notifications (`NotificationFilterPolicy`)**: Categorizes alerts and suppresses OTPs, promos, and banking notifications from indexing.
- **Apps (`AndroidInstalledAppsConnector` + `OpenAppTool`)**: Expands common app aliases (`WhatsApp`, `Instagram`, `Gmail`, `YouTube`, `Maps`, `Spotify`, `Chrome`, `Camera`, etc.) with multi-candidate confirmation.
