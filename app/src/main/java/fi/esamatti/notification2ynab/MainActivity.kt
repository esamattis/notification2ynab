package fi.esamatti.notification2ynab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import fi.esamatti.notification2ynab.ui.Notification2YnabRoot
import fi.esamatti.notification2ynab.ui.theme.Notification2YnabTheme

/**
 * Single-activity Compose entry point for Notification2YNAB.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as Notification2YnabApp).container
        setContent {
            Notification2YnabTheme {
                Notification2YnabRoot(container = container)
            }
        }
    }
}
