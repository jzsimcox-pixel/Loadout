package app.loadout.debug

/** What the setup guide needs to know to pick the next step. wireless is null when Android won't say. */
data class LinkChecks(
    val developer: Boolean,
    val wifi: Boolean,
    val wireless: Boolean?,
    val notifications: Boolean,
    val paired: Boolean,
    val connected: Boolean,
    val error: String? = null,
)

/** The steps of the wireless debugging guide, in the order the user meets them. */
enum class LinkStep { NOTIFICATIONS, DEVELOPER, WIFI, WIRELESS, PAIR, CONNECT, DONE }

object LinkSteps {
    /** The first thing still to do. */
    fun next(checks: LinkChecks): LinkStep = when {
        checks.connected -> LinkStep.DONE
        // Loadout prompts through notifications while the user is in Android's settings, and
        // the pairing code is typed into one. A device that is already paired can skip this.
        !checks.paired && !checks.notifications -> LinkStep.NOTIFICATIONS
        !checks.developer -> LinkStep.DEVELOPER
        !checks.wifi -> LinkStep.WIFI
        checks.wireless == false -> LinkStep.WIRELESS
        checks.paired -> LinkStep.CONNECT
        else -> LinkStep.PAIR
    }

    /**
     * What to tell the user when wireless debugging could not be found.
     * wireless: what Android says about the switch now. restarted: Loadout already switched it
     * off and on again itself.
     */
    fun notFound(wireless: Boolean?, restarted: Boolean): String = when {
        // Android switches it back off on a Wi-Fi network it has not been told to trust.
        wireless == false ->
            "Android switched wireless debugging back off. It does that on a Wi-Fi network it hasn't approved: " +
                "switch Wireless debugging on in Developer options and choose \"Always allow on this network\" when Android asks."
        restarted ->
            "Loadout couldn't find wireless debugging, even after switching it off and on again. " +
                "Turn Wi-Fi off and on, then try again."
        else ->
            "Loadout couldn't find wireless debugging. In Developer options, switch Wireless debugging off and on again, then try again."
    }
}
