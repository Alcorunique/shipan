package cn.shipan.app

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.ComposeUIViewController
import kotlin.io.encoding.Base64
import org.jetbrains.skia.Image
import platform.UIKit.UIViewController

// All iPhone screens provide visible back or dismiss controls.
@Composable internal actual fun PlatformBack(enabled: Boolean, onBack: () -> Unit) = Unit
@Composable internal actual fun FullscreenBars() = Unit
internal actual fun decodePreview(jpeg: String) =
    Image.makeFromEncoded(Base64.Default.decode(jpeg)).toComposeImageBitmap()

fun mainController(host: Platform, startTab: Int): UIViewController = ComposeUIViewController {
    val scope = rememberCoroutineScope()
    val model = remember { MarketModel(host, scope) }
    Shipan(model, startTab)
}
