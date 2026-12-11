package com.ironveil.arksms.sms

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ironveil.arksms.data.rememberSettingsState
import com.ironveil.arksms.ionicons.ChatbubblesOutline
import com.ironveil.arksms.ionicons.Ionicons
import com.ironveil.arksms.openDefaultAppsSettings
import com.ironveil.arksms.theme.AppTheme

/**
 * Opened when something asks the default texting app to write a text (an `sms:` link, Share,
 * the dialer's "Send message"). Android requires a default texting app to have this. Ark SMS
 * never sends a text, so it only says so and points to Default apps settings.
 */
class NoSendActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val settings = rememberSettingsState()
            AppTheme(settings.settings) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Ionicons.ChatbubblesOutline, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(64.dp))
                        Text("Ark SMS doesn't send texts", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                        Text(
                            "Ark SMS is your default texting app only while it restores a backup. To send a text, switch back to your usual texting app.",
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = { openDefaultAppsSettings(this@NoSendActivity); finish() },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                        ) { Text("Switch back") }
                        OutlinedButton(
                            onClick = { finish() },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                        ) { Text("Close") }
                    }
                }
            }
        }
    }
}
