package app.melobox.plugin;

// Contract between the Melobox full build and plugin APKs.
// Changing or removing a method breaks installed plugins: bump PluginContract.API_VERSION.
interface IMeloboxPlugin {
    int getApiVersion();
    String getDisplayName();
}
