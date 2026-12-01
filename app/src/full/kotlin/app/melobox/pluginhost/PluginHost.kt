package app.melobox.pluginhost

import app.melobox.plugin.PluginContract

/**
 * Discovers and binds plugin APKs. Exists only in the full flavor; the play APK is checked
 * for its absence by the verifyPlayHasNoPluginCode task.
 */
object PluginHost {
    val apiVersion: Int get() = PluginContract.API_VERSION
}
