package com.thunder5912.airftp.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thunder5912.airftp.R
import com.thunder5912.airftp.service.FtpNsdService
import com.thunder5912.airftp.service.FtpServerState
import com.thunder5912.airftp.service.NetworkUtils
import com.thunder5912.airftp.ui.theme.LocalAirFtpColors
import com.thunder5912.airftp.ui.theme.MonoFontFamily

@Composable
fun BroadcastHeroCard(
    serverState: FtpServerState,
    configuredName: String,
    configuredPort: String,
    onToggleServer: () -> Unit,
    onCopyUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalAirFtpColors.current
    val isRunning = serverState.serverStatus == FtpServerState.ServerStatus.RUNNING
    val isStarting = serverState.serverStatus == FtpServerState.ServerStatus.STARTING
    val isError = serverState.serverStatus == FtpServerState.ServerStatus.ERROR

    val accentColor by animateColorAsState(
        targetValue = when {
            isRunning -> semantic.signalLive
            isStarting -> MaterialTheme.colorScheme.primary
            isError -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.primary
        },
        animationSpec = tween(300),
        label = "accentColor"
    )

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val buttonScale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "powerButtonScale"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "sonarPulse")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isRunning) 2600 else 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase"
    )
    val breathe by infiniteTransition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathe"
    )

    val activeUrl = if (isRunning) {
        serverState.getFtpUrl()
    } else {
        val displayPort = configuredPort.ifBlank { "2121" }
        val displayIp = if (serverState.ipAddress == NetworkUtils.NO_IP) "192.168.x.x" else serverState.ipAddress
        "ftp://$displayIp:$displayPort"
    }

    val mDnsLabel = when (serverState.nsdStatus) {
        FtpServerState.NsdStatus.REGISTERED -> "${serverState.registeredServiceName}.${FtpNsdService.SERVICE_TYPE_FTP}"
        FtpServerState.NsdStatus.REGISTERING -> "Registering ${configuredName}..."
        FtpServerState.NsdStatus.ERROR -> "mDNS registration failed"
        FtpServerState.NsdStatus.OFF -> "$configuredName.${FtpNsdService.SERVICE_TYPE_FTP}"
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isRunning) 1.5.dp else 1.dp,
            color = if (isRunning) accentColor.copy(alpha = 0.45f) else semantic.hairline
        ),
        tonalElevation = if (isRunning) 4.dp else 1.dp
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Subtle atmospheric radial wash at top
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                accentColor.copy(alpha = if (isRunning) 0.14f else 0.06f),
                                Color.Transparent
                            ),
                            center = Offset(540f, 340f),
                            radius = 620f
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Status + Wi-Fi Link Pill Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (isRunning) semantic.signalLiveContainer
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isRunning -> semantic.signalLive.copy(alpha = breathe)
                                        isError -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                    }
                                )
                        )
                        Text(
                            text = when (serverState.serverStatus) {
                                FtpServerState.ServerStatus.RUNNING -> stringResource(R.string.status_live)
                                FtpServerState.ServerStatus.STARTING -> stringResource(R.string.status_starting)
                                FtpServerState.ServerStatus.ERROR -> stringResource(R.string.status_error)
                                FtpServerState.ServerStatus.STOPPED -> stringResource(R.string.status_standby)
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (isRunning) semantic.onSignalLiveContainer else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    val linkIcon = when (serverState.networkMode) {
                        NetworkUtils.NetworkMode.HOTSPOT -> Icons.Rounded.WifiTethering
                        NetworkUtils.NetworkMode.WIFI, NetworkUtils.NetworkMode.ETHERNET -> Icons.Rounded.Wifi
                        NetworkUtils.NetworkMode.NONE -> Icons.Rounded.WifiOff
                    }
                    val linkLabel = when (serverState.networkMode) {
                        NetworkUtils.NetworkMode.HOTSPOT -> "Hotspot"
                        NetworkUtils.NetworkMode.WIFI -> "Wi-Fi"
                        NetworkUtils.NetworkMode.ETHERNET -> "Ethernet"
                        NetworkUtils.NetworkMode.NONE -> "No LAN"
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = linkIcon,
                            contentDescription = "$linkLabel status",
                            tint = if (serverState.isWifiConnected) semantic.signalLive else semantic.signalAmber,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = linkLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Sonar Rings + Large Tactile Power Toggle Button
                Box(
                    modifier = Modifier.size(188.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val minRadius = size.minDimension * 0.30f
                        val maxRadius = size.minDimension * 0.49f

                        // Static precision guide ring
                        drawCircle(
                            color = accentColor.copy(alpha = if (isRunning) 0.22f else 0.12f),
                            radius = maxRadius * 0.88f,
                            center = center,
                            style = Stroke(width = 1.5.dp.toPx())
                        )

                        if (isRunning || isStarting) {
                            for (i in 0..2) {
                                val phase = (wavePhase + i / 3f) % 1f
                                val radius = minRadius + (maxRadius - minRadius) * phase
                                val alpha = (1f - phase) * (if (isRunning) 0.45f else 0.25f)
                                drawCircle(
                                    color = accentColor.copy(alpha = alpha),
                                    radius = radius,
                                    center = center,
                                    style = Stroke(width = (2.5f - phase * 1.2f).dp.toPx())
                                )
                            }
                        } else {
                            drawCircle(
                                color = accentColor.copy(alpha = 0.08f),
                                radius = maxRadius * 0.72f,
                                center = center,
                                style = Stroke(width = 1.dp.toPx())
                            )
                        }
                    }

                    val buttonBg = if (isRunning) {
                        Brush.linearGradient(
                            colors = listOf(semantic.signalLive, Color(0xFF047857))
                        )
                    } else {
                        Brush.linearGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.secondary
                            )
                        )
                    }

                    val toggleLabel = if (isRunning || isStarting) {
                        stringResource(R.string.stop_server)
                    } else {
                        stringResource(R.string.start_server)
                    }

                    Box(
                        modifier = Modifier
                            .scale(buttonScale)
                            .size(116.dp)
                            .clip(CircleShape)
                            .background(buttonBg)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = ripple(bounded = true, color = Color.White),
                                role = Role.Button,
                                onClick = onToggleServer
                            )
                            .semantics {
                                contentDescription = toggleLabel
                            }
                            .testTag("toggle_server_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = if (isRunning || isStarting) Icons.Rounded.Stop else Icons.Rounded.PowerSettingsNew,
                                contentDescription = null,
                                tint = if (isRunning) Color.White else MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(38.dp)
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (isRunning || isStarting) "STOP" else "START",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.4.sp
                                ),
                                color = if (isRunning) Color.White else MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Active Endpoint Readout Bar
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isRunning) 0.9f else 0.55f),
                    border = BorderStroke(1.dp, semantic.hairline)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "FTP ENDPOINT",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = activeUrl,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 16.sp
                                ),
                                color = if (isRunning) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("ftp_endpoint_text")
                            )
                        }
                        IconButton(
                            onClick = { onCopyUrl(activeUrl) },
                            modifier = Modifier.testTag("copy_url_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = stringResource(R.string.copy_url),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // mDNS / NSD Auto-Discovery Status Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (serverState.nsdStatus == FtpServerState.NsdStatus.REGISTERED) {
                                semantic.signalLiveContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            }
                        )
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Radar,
                        contentDescription = "mDNS discovery status",
                        tint = when (serverState.nsdStatus) {
                            FtpServerState.NsdStatus.REGISTERED -> semantic.signalLive
                            FtpServerState.NsdStatus.ERROR -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = mDnsLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when {
                            serverState.hotspotMdnsActive && serverState.networkMode == NetworkUtils.NetworkMode.HOTSPOT -> "AP mDNS"
                            serverState.nsdStatus == FtpServerState.NsdStatus.REGISTERED -> "ACTIVE"
                            serverState.nsdStatus == FtpServerState.NsdStatus.REGISTERING -> "SYNC"
                            serverState.nsdStatus == FtpServerState.NsdStatus.ERROR -> "ERR"
                            else -> "IDLE"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = when (serverState.nsdStatus) {
                            FtpServerState.NsdStatus.REGISTERED -> semantic.signalLive
                            FtpServerState.NsdStatus.ERROR -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
    }
}
