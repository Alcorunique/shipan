package cn.shipan.app

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.*

@Composable internal actual fun PlatformBack(enabled: Boolean, onBack: () -> Unit) {
    BackHandler(enabled, onBack)
}
@Composable internal actual fun FullscreenBars() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}
internal actual fun decodePreview(jpeg: String) = Base64.decode(jpeg, Base64.NO_WRAP).let {
    BitmapFactory.decodeByteArray(it,0,it.size).asImageBitmap()
}
