package com.travelogue.app.core.storage

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/**
 * Counts files fetched by sync. An image whose file was not on the phone yet (a shared trip's photo
 * still downloading) watches this to load as soon as the file lands.
 */
object MediaDownloads {
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    fun arrived() = _version.update { it + 1 }
}

/** Whether [file] is on the phone, checked again each time sync downloads files. */
@Composable
fun rememberFilePresent(file: File): Boolean {
    val version by MediaDownloads.version.collectAsState()
    return remember(file, version) { file.exists() }
}
