# DeskDock 3.0

Landscape Android desk display (min API 26). Native measured layouts replace the manually positioned Canvas. DashboardController owns independent coroutine refresh jobs and publishes immutable StateFlow snapshots. Calendar Provider observer plus one-minute polling, Open-Meteo current and forecast cache, Android battery, Media3 RTSP full-screen session, work-hour dimming and optional rest, diagnostics and categorized settings.

The existing deskdock SharedPreferences name and keys are retained to avoid destructive migration. Existing RTSP credentials remain on-device. Debug APK is built directly from versioned sources; no source rewriting. Debug builds may require the same signing key for in-place upgrades.

CI: unit tests and assembleDebug, then upload APK. Device-specific camera and continuous operation still require physical validation.
