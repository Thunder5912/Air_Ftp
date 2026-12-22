package com.thunder5912.airftp.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.thunder5912.airftp.R
import com.thunder5912.airftp.service.FtpServerConfig
import com.thunder5912.airftp.service.FtpServerState
import com.thunder5912.airftp.service.NetworkUtils
import com.thunder5912.airftp.ui.AirFtpUiState
import com.thunder5912.airftp.ui.components.BroadcastHeroCard
import com.thunder5912.airftp.ui.theme.LocalAirFtpColors
import com.thunder5912.airftp.ui.theme.MonoFontFamily

@Composable
fun BroadcastScreen(
    uiState: AirFtpUiState,
    onToggleServer: () -> Unit,
    onRestartServer: () -> Unit,
    onCopyUrl: (String) -> Unit,
    onServerNameChange: (String) -> Unit,
    onSelectRootScope: (FtpServerConfig.RootScope) -> Unit,
    onRequestStoragePermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWide = maxWidth >= 720.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = if (isWide) 1040.dp else 600.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Storage Permission Banner
                AnimatedVisibility(visible = !uiState.permissions.hasStorageAccess) {
                    PermissionBannerCard(
                        icon = Icons.Rounded.Storage,
                        title = stringResource(R.string.permission_storage_title),
                        description = stringResource(R.string.permission_storage_desc),
                        actionLabel = stringResource(R.string.permission_grant),
                        onAction = onRequestStoragePermission,
                        testTag = "grant_storage_banner_button"
                    )
                }

                // Notification Permission Banner (Android 13+)
                AnimatedVisibility(visible = uiState.permissions.hasStorageAccess && !uiState.permissions.hasNotificationPermission) {
                    PermissionBannerCard(
                        icon = Icons.Rounded.NotificationsActive,
                        title = stringResource(R.string.permission_notif_title),
                        description = stringResource(R.string.permission_notif_desc),
                        actionLabel = stringResource(R.string.permission_grant),
                        onAction = onRequestNotificationPermission,
                        testTag = "grant_notif_banner_button"
                    )
                }

                // Error Banner
                AnimatedVisibility(visible = !uiState.serverState.errorMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = "Error",
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = uiState.serverState.errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                if (isWide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        BroadcastHeroCard(
                            serverState = uiState.serverState,
                            configuredName = uiState.serverNameDraft,
                            configuredPort = uiState.portDraft,
                            onToggleServer = onToggleServer,
                            onCopyUrl = onCopyUrl,
                            modifier = Modifier.weight(1.05f)
                        )
                        Column(
                            modifier = Modifier.weight(0.95f),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            TelemetryStrip(serverState = uiState.serverState)
                            ServerIdentityCard(
                                uiState = uiState,
                                onServerNameChange = onServerNameChange,
                                onSelectRootScope = onSelectRootScope,
                                onRestartServer = onRestartServer
                            )
                            VlcTipCard(
                                displayName = if (uiState.serverState.serverStatus == FtpServerState.ServerStatus.RUNNING) {
                                    uiState.serverState.registeredServiceName
                                } else {
                                    uiState.serverNameDraft.ifBlank { FtpServerConfig.DEFAULT_SERVER_NAME }
                                },
                                serverState = uiState.serverState
                            )
                        }
                    }
                } else {
                    BroadcastHeroCard(
                        serverState = uiState.serverState,
                        configuredName = uiState.serverNameDraft,
                        configuredPort = uiState.portDraft,
                        onToggleServer = onToggleServer,
                        onCopyUrl = onCopyUrl
                    )

                    TelemetryStrip(serverState = uiState.serverState)

                    ServerIdentityCard(
                        uiState = uiState,
                        onServerNameChange = onServerNameChange,
                        onSelectRootScope = onSelectRootScope,
                        onRestartServer = onRestartServer
                    )

                    VlcTipCard(
                        displayName = if (uiState.serverState.serverStatus == FtpServerState.ServerStatus.RUNNING) {
                            uiState.serverState.registeredServiceName
                        } else {
                            uiState.serverNameDraft.ifBlank { FtpServerConfig.DEFAULT_SERVER_NAME }
                        },
                        serverState = uiState.serverState
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun TelemetryStrip(serverState: FtpServerState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MetricTile(
            icon = Icons.Rounded.Devices,
            label = "CLIENTS",
            value = serverState.activeClients.size.toString(),
            modifier = Modifier.weight(1f)
        )
        MetricTile(
            icon = Icons.Rounded.Speed,
            label = "SPEED",
            value = NetworkUtils.formatSpeed(serverState.bytesPerSecond),
            modifier = Modifier.weight(1f)
        )
        MetricTile(
            icon = Icons.Rounded.SwapVert,
            label = "STREAMED",
            value = NetworkUtils.formatBytes(serverState.totalBytesTransferred),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun MetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val semantic = LocalAirFtpColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, semantic.hairline)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ServerIdentityCard(
    uiState: AirFtpUiState,
    onServerNameChange: (String) -> Unit,
    onSelectRootScope: (FtpServerConfig.RootScope) -> Unit,
    onRestartServer: () -> Unit
) {
    val semantic = LocalAirFtpColors.current
    val focusManager = LocalFocusManager.current

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, semantic.hairline)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Broadcast Identity",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LockOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (uiState.anonymousAllowed) "Anon" else "Auth",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "·",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (uiState.readOnly) "Read-Only" else "Read/Write",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            OutlinedTextField(
                value = uiState.serverNameDraft,
                onValueChange = onServerNameChange,
                label = { Text(stringResource(R.string.server_name_label)) },
                supportingText = { Text(stringResource(R.string.server_name_helper)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("server_name_input")
            )

            // Quick shared folder scope selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Shared Folder",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FtpServerConfig.RootScope.entries.forEach { scope ->
                        val selected = uiState.rootScope == scope
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectRootScope(scope) },
                            label = {
                                Text(
                                    text = scope.label,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("scope_chip_${scope.key.lowercase()}")
                        )
                    }
                }
            }

            AnimatedVisibility(visible = uiState.restartRequiredBanner) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = semantic.signalAmberContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = semantic.signalAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Restart to apply changes",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = semantic.onSignalAmberContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onRestartServer,
                            modifier = Modifier.testTag("apply_restart_button")
                        ) {
                            Text(
                                text = "Apply",
                                color = semantic.signalAmber,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VlcTipCard(
    displayName: String,
    serverState: FtpServerState
) {
    val isHotspot = serverState.networkMode == NetworkUtils.NetworkMode.HOTSPOT
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f))
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tv,
                    contentDescription = "Android TV VLC",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(9.dp)
                        .size(22.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (isHotspot) "Mobile Hotspot TV Mode" else stringResource(R.string.vlc_tip_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (isHotspot) {
                        "Direct hotspot mDNS is enabled for VLC → Browse → Local Network → $displayName. If your TV hides mDNS, add ${serverState.getFtpUrl()} in VLC → Browse → +."
                    } else {
                        stringResource(R.string.vlc_tip_body, displayName)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PermissionBannerCard(
    icon: ImageVector,
    title: String,
    description: String,
    actionLabel: String,
    onAction: () -> Unit,
    testTag: String
) {
    val semantic = LocalAirFtpColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = semantic.signalAmberContainer,
        border = BorderStroke(1.dp, semantic.signalAmber.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = semantic.signalAmber,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = semantic.onSignalAmberContainer
                )
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = semantic.onSignalAmberContainer.copy(alpha = 0.9f)
            )
            Button(
                onClick = onAction,
                colors = ButtonDefaults.buttonColors(
                    containerColor = semantic.signalAmber,
                    contentColor = MaterialTheme.colorScheme.surface
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag(testTag)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = actionLabel)
            }
        }
    }
}
