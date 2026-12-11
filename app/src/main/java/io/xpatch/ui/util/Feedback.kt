package io.xpatch.ui.util

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

internal fun Context.showMessage(message: String) {
    val app = applicationContext
    app.mainExecutor.execute {
        Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun rememberShowMessage(): (String) -> Unit {
    val app = LocalContext.current.applicationContext
    return remember(app) { app::showMessage }
}
