package com.thunder5912.airftp.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.thunder5912.airftp.service.FtpServerConfig
import com.thunder5912.airftp.ui.AirFtpUiState
import com.thunder5912.airftp.ui.theme.LocalAirFtpColors
import com.thunder5912.airftp.ui.theme.MonoFontFamily

@Composable
fun SettingsScreen(
    uiState: AirFtpUiState,
    onServerNameChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onToggleAnonymous: (Boolean) -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onToggleReadOnly: (Boolean) -> Unit,
    onToggleWakeLock: (Boolean) -> Unit,
    onToggleMulticastLock: (Boolean) -> Unit,
    onRestartServer: () -> Unit,
    onRequestStoragePermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    var passwordVisible by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            AnimatedVisibility(visible = uiState.restartRequiredBanner) {
                Button(
                    onClick = onRestartServer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("settings_apply_restart_button")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Restart Server to Apply Settings")
                }
            }

            // Network & Discovery
            SettingsSectionCard(
                icon = Icons.Rounded.Dns,
                title = "Server & mDNS Discovery"
            ) {
                OutlinedTextField(
                    value = uiState.serverNameDraft,
                    onValueChange = onServerNameChange,
                    label = { Text("Broadcast Name") },
                    supportingText = { Text("Shown in VLC as _ftp._tcp. on your Wi-Fi") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_server_name_input")
                )
                OutlinedTextField(
                    value = uiState.portDraft,
                    onValueChange = onPortChange,
                    label = { Text("FTP Port") },
                    isError = uiState.portError != null,
                    supportingText = {
                        Text(uiState.portError ?: "Default 2121 (unprivileged port recommended)")
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = MonoFontFamily),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_port_input")
                )
                SettingsToggleRow(
                    title = "Wi-Fi Multicast Lock",
                    subtitle = "Prevents Wi-Fi sleep filters from dropping mDNS discovery packets",
                    checked = uiState.multicastLockEnabled,
                    onCheckedChange = onToggleMulticastLock,
                    testTag = "multicast_lock_switch"
                )
                HorizontalDivider(color = LocalAirFtpColors.current.hairline)
                SettingsToggleRow(
                    title = "Keep Wake Lock Active",
                    subtitle = "Prevents CPU throttling when streaming video with screen off",
                    checked = uiState.keepWakeLock,
                    onCheckedChange = onToggleWakeLock,
                    testTag = "wake_lock_switch"
                )
            }

            // Authentication & Access
            SettingsSectionCard(
                icon = Icons.Rounded.Lock,
                title = "Authentication & Access"
            ) {
                SettingsToggleRow(
                    title = "Allow Anonymous Login",
                    subtitle = "Best for instant VLC discovery on Android TV without typing credentials",
                    checked = uiState.anonymousAllowed,
                    onCheckedChange = onToggleAnonymous,
                    testTag = "anonymous_switch"
                )

                AnimatedVisibility(visible = !uiState.anonymousAllowed) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        HorizontalDivider(color = LocalAirFtpColors.current.hairline)
                        OutlinedTextField(
                            value = uiState.usernameDraft,
                            onValueChange = onUsernameChange,
                            label = { Text("Username") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("username_input")
                        )
                        OutlinedTextField(
                            value = uiState.passwordDraft,
                            onValueChange = onPasswordChange,
                            label = { Text("Password") },
                            singleLine = true,
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(
                                    onClick = { passwordVisible = !passwordVisible },
                                    modifier = Modifier.testTag("toggle_password_visibility")
                                ) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (passwordVisible) "Hide password" else "Show password"
                                    )
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("password_input")
                        )
                    }
                }

                HorizontalDivider(color = LocalAirFtpColors.current.hairline)
                SettingsToggleRow(
                    title = "Read-Only Mode",
                    subtitle = "Blocks file uploads, renames, and deletions from remote clients",
                    checked = uiState.readOnly,
                    onCheckedChange = onToggleReadOnly,
                    testTag = "read_only_switch"
                )

                Text(
                    text = "Root path: ${uiState.rootScope.resolveDirectory().absolutePath}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Permissions & Diagnostics
            SettingsSectionCard(
                icon = Icons.Rounded.Security,
                title = "Permissions & System Status"
            ) {
                PermissionStatusRow(
                    icon = Icons.Rounded.Storage,
                    title = if (uiState.permissions.requiresAllFilesAccess) "All Files Access" else "Storage Read Access",
                    granted = uiState.permissions.hasStorageAccess,
                    grantedText = "Granted",
                    missingText = "Required",
                    onGrant = onRequestStoragePermission,
                    testTag = "settings_grant_storage_button"
                )
                HorizontalDivider(color = LocalAirFtpColors.current.hairline)
                PermissionStatusRow(
                    icon = Icons.Rounded.Notifications,
                    title = "Background Notification",
                    granted = uiState.permissions.hasNotificationPermission,
                    grantedText = "Allowed",
                    missingText = "Off",
                    onGrant = onRequestNotificationPermission,
                    testTag = "settings_grant_notif_button"
                )
                HorizontalDivider(color = LocalAirFtpColors.current.hairline)
                PermissionStatusRow(
                    icon = Icons.Rounded.Wifi,
                    title = "Wi-Fi / Hotspot Link",
                    granted = uiState.serverState.isWifiConnected,
                    grantedText = "${uiState.serverState.networkMode.label} · ${uiState.serverState.ipAddress}",
                    missingText = "Offline",
                    onGrant = null,
                    testTag = "settings_wifi_status"
                )
            }

            Text(
                text = "AirFTP · Port ${FtpServerConfig.DEFAULT_PORT} default · Service type _ftp._tcp.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 4.dp, bottom = 16.dp)
            )
        }
    }
}

@Composable
private fun SettingsSectionCard(
    icon: ImageVector,
    title: String,
    content: @Composable () -> Unit
) {
    val semantic = LocalAirFtpColors.current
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            content()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun PermissionStatusRow(
    icon: ImageVector,
    title: String,
    granted: Boolean,
    grantedText: String,
    missingText: String,
    onGrant: (() -> Unit)?,
    testTag: String
) {
    val semantic = LocalAirFtpColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = if (granted) semantic.signalLive else semantic.signalAmber,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = if (granted) grantedText else missingText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (granted) semantic.signalLive else semantic.signalAmber
                )
            }
        }
        if (!granted && onGrant != null) {
            OutlinedButton(
                onClick = onGrant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag(testTag)
            ) {
                Text("Grant", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold))
            }
        }
    }
}
