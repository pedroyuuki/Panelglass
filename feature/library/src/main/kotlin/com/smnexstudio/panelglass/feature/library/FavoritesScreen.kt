package com.smnexstudio.panelglass.feature.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smnexstudio.panelglass.core.model.Site
import com.smnexstudio.panelglass.core.ui.Tokens
import com.smnexstudio.panelglass.core.ui.LocalAppTheme
import com.smnexstudio.panelglass.core.ui.themeBackground
import com.smnexstudio.panelglass.core.ui.R as UiR

/** The starred sites, the one read most recently first; the star removes a site from here, the gear opens its settings. */
@Composable
fun FavoritesScreen(onOpenSite: (Site) -> Unit, vm: LibraryViewModel = hiltViewModel()) {
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    var configuring by remember { mutableStateOf<Site?>(null) }
    Column(Modifier.fillMaxSize().themeBackground(LocalAppTheme.current)) {
        Text(
            stringResource(UiR.string.nav_favorites),
            style = MaterialTheme.typography.titleLarge, color = Tokens.Ink,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
        )
        if (favorites?.isEmpty() == true) {
            Text(stringResource(UiR.string.favorites_empty), style = MaterialTheme.typography.bodySmall, color = Tokens.InkSoft, modifier = Modifier.padding(16.dp))
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(favorites.orEmpty(), key = { it.id }) { s ->
                SiteCard(s, onOpen = { onOpenSite(s) }, onFavorite = { vm.toggleFavorite(s) }, onSettings = { configuring = s })
            }
        }
    }
    configuring?.let { site -> SiteSettingsSheet(site, vm, onDismiss = { configuring = null }) }
}
