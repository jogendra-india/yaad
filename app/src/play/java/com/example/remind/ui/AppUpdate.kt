package com.example.remind.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.example.remind.BuildConfig
import com.example.remind.tr

/** Play Store build: Google Play installs updates, so there is nothing to check here. */
@Composable
fun AppUpdateSection() {
    ListItem(
        headlineContent = { Text("Yaad ${BuildConfig.VERSION_NAME}") },
        supportingContent = {
            Text(tr("Naye version Play Store se aate hain.", "New versions come from the Play Store."))
        },
        leadingContent = { Icon(Icons.Default.SystemUpdate, null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
