package app.melobox.plugin

/** Constants shared by the host (full build) and plugin APKs. */
object PluginContract {
    /** Version of [IMeloboxPlugin]. Plugins report theirs; the host rejects unknown versions. */
    const val API_VERSION = 1

    /** Intent action a plugin's bound service declares so the host can discover it. */
    const val ACTION_BIND = "app.melobox.plugin.action.BIND"

    /** Signature-level permission guarding plugin services: only our signing key can use it. */
    const val PERMISSION = "app.melobox.permission.PLUGIN"
}
