package app.materialtube

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
fun rememberOnline(): Boolean {
    val cm = LocalContext.current.getSystemService(ConnectivityManager::class.java)
    var online by remember { mutableStateOf(cm.activeNetwork != null) }
    DisposableEffect(cm) {
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { online = true }
            override fun onLost(network: Network) { online = cm.activeNetwork != null }
        }
        if (Build.VERSION.SDK_INT >= 24) cm.registerDefaultNetworkCallback(cb)
        else cm.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), cb)
        onDispose { cm.unregisterNetworkCallback(cb) }
    }
    return online
}

@Composable
fun StatusBar(online: Boolean) {
    var restored by remember { mutableStateOf(false) }
    var was by remember { mutableStateOf(online) }
    LaunchedEffect(online) {
        if (online && !was) { restored = true; delay(2000); restored = false }
        was = online
    }
    AnimatedVisibility(!online || restored) {
        Surface(color = if (online) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer) {
            Text(
                if (online) str(R.string.conn_restored) else str(R.string.no_connection),
                Modifier.fillMaxWidth().padding(8.dp), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}
