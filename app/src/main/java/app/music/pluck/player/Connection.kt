package app.music.pluck.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the phone has a connection, following it as it comes and goes, so music that stopped for
 * want of one can carry on when it's back. A network counts as soon as Android has it, without
 * waiting for its own check that the internet can be reached, which some networks block.
 */
class Connection(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val state = MutableStateFlow(manager.activeNetwork != null)

    /** True while there's a connection. */
    val online: StateFlow<Boolean> = state.asStateFlow()

    init {
        manager.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    state.value = true
                }

                override fun onLost(network: Network) {
                    state.value = false
                }
            },
        )
    }
}
