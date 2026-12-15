package io.github.cloudmail

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.remember
import io.github.cloudmail.data.CloudMailController
import io.github.cloudmail.data.CloudMailRepository
import io.github.cloudmail.ui.navigation.CloudMailAppShell
import io.github.cloudmail.ui.theme.CloudMailTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = CloudMailRepository(applicationContext)
        setContent {
            val controller = remember { CloudMailController(repository) }
            CloudMailTheme(
                themeMode = controller.themeMode,
                monetEnabled = controller.monetEnabled,
            ) {
                CloudMailAppShell(controller = controller)
            }
        }
    }
}
