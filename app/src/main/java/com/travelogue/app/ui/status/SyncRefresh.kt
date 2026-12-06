package com.travelogue.app.ui.status

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.travelogue.app.core.designsystem.theme.Travel
import com.travelogue.app.ui.common.appContainer
import kotlinx.coroutines.launch

/**
 * Pull down to sync now. Only works while signed in; signed out, it is a plain box.
 * A failed sync says why in a toast (the status line shows it too).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncRefreshBox(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val c = appContainer()
    val account by c.accounts.account.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = rememberPullToRefreshState()
    var refreshing by remember { mutableStateOf(false) }

    val onRefresh: () -> Unit = {
        if (!refreshing) {
            refreshing = true
            scope.launch {
                c.sync.syncNow().onFailure {
                    val why = c.sync.status.value.error ?: it.message ?: "Couldn't sync"
                    Toast.makeText(context, why, Toast.LENGTH_LONG).show()
                }
                refreshing = false
            }
        }
    }

    // PullToRefreshBox spelled out: this material3 version's box can't be switched off while signed out.
    Box(modifier.pullToRefresh(isRefreshing = refreshing, state = state, enabled = account != null, onRefresh = onRefresh)) {
        content()
        PullToRefreshDefaults.Indicator(
            state = state,
            isRefreshing = refreshing,
            modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars).padding(top = 4.dp),
            containerColor = Travel.colors.cardHigh,
            color = Travel.colors.accent,
        )
    }
}
