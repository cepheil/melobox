package app.melobox

/**
 * Ways to support the project, shown on Settings → Support Melobox. Only the full build has them
 * ([Distribution.support]): Google Play forbids links to outside payments. The same addresses are
 * on melobox.app/support: change both together.
 */
data class SupportLinks(
    val kofiUrl: String,
    val wallets: List<Wallet>,
    /** Null until the public repository is open. */
    val githubUrl: String?,
) {
    /** [uriScheme]: opens an installed wallet app with the address (BIP 21, EIP 681); null where there is no common one. */
    data class Wallet(val coin: String, val network: String, val address: String, val uriScheme: String?)
}
