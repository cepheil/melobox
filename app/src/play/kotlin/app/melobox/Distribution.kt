package app.melobox

/**
 * Build-specific capabilities. Each flavor has its own copy of this object with the same API,
 * so shared code never references flavor-only classes directly.
 */
object Distribution {
    const val NAME = "play"

    /** Plugin API version, or null when this build has no plugin support. */
    val pluginApiVersion: Int? = null

    /** Link sent by "Share Melobox": the app's Play listing. */
    const val SHARE_URL = "https://play.google.com/store/apps/details?id=app.melobox"

    /** Donation links: none in the Play build (Play forbids links to outside payments). */
    val support: SupportLinks? = null

    /** No update check of its own: Google Play updates this build. */
    val updateRepo: String? = null

    /** No catalogs: most free-licence music is non-commercial, and this build shows ads. */
    const val catalogs: Boolean = false

    /** No catalogs in this build. */
    val jamendoClientId: String? = null
}
