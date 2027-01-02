package app.ramblepodcast.ui.settings

internal data class LicenseEntry(
    val title: String,
    val license: String,
    val assets: List<String>,
    val termsUrl: String? = null,
)

internal val licenseEntries = listOf(
    LicenseEntry("Ramble", "GPLv3 with linking exception", listOf("ramble.txt", "gpl-3.0.txt")),
    LicenseEntry("AndroidX, Kotlin and other libraries", "Apache License 2.0", listOf("apache-notices.txt", "apache-2.0.txt")),
    LicenseEntry("Google Play services", "Android SDK License", listOf("google-play-services.txt"),
        "https://developer.android.com/studio/terms"),
    LicenseEntry("GitHub mark (Octicons)", "MIT License", listOf("octicons.txt")),
)

