package app.melobox

import app.melobox.pluginhost.PluginHost

/**
 * Build-specific capabilities. Each flavor has its own copy of this object with the same API,
 * so shared code never references flavor-only classes directly.
 */
object Distribution {
    const val NAME = "full"

    /** Plugin API version, or null when this build has no plugin support. */
    val pluginApiVersion: Int? = PluginHost.apiVersion

    /** Link sent by "Share Melobox": the site, which offers the GitHub/F-Droid download. */
    const val SHARE_URL = "https://melobox.app"

    /** Donation links (Settings → Support Melobox). */
    val support: SupportLinks? = SupportLinks(
        kofiUrl = "https://ko-fi.com/melobox",
        wallets = listOf(
            SupportLinks.Wallet("USDT", "TRON (TRC-20)", "TQu91povxFxuzUvVXwbo79BwSNc37Q9rnC", uriScheme = null),
            SupportLinks.Wallet("ETH · USDC", "Ethereum (ERC-20)", "0x51a29cf4dde7ea247efc8ebae2612a5af6c61ec0", uriScheme = "ethereum"),
            SupportLinks.Wallet("BTC", "Bitcoin", "1ucBM4F24Rxr8BQGLjVq4U8xumbwqnVPb", uriScheme = "bitcoin"),
        ),
        githubUrl = "https://github.com/cepheil/melobox",
    )

    /** GitHub repository whose releases the app checks for updates (Settings → App). */
    val updateRepo: String? = "cepheil/melobox"

    /** Free-licence music catalogs in Explore (their NC licences rule out the ad-supported build). */
    const val catalogs: Boolean = true

    /** Jamendo API client id (public by design: it ships in the APK; read-only use, no OAuth). */
    val jamendoClientId: String? = "8c4244be"
}
