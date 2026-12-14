package com.tcast.cmp.theme

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Two-Layer Soft-Tonal Shell:
 * Soft blue header tint backdrop seamlessly meeting a 28dp top-rounded content canvas.
 */
@Composable
fun TwoLayerSoftTonalShell(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    navigationIcon: (@Composable () -> Unit)? = null,
    headerActions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    val ext = TcastThemeTokens.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ext.headerTint)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (navigationIcon != null) {
                    navigationIcon()
                }
                Text(
                    text = title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = ext.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = headerActions
                )
            }
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = ext.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(topStart = TcastRadii.sheet, topEnd = TcastRadii.sheet))
                .background(ext.sheetCanvas),
            content = content
        )
    }
}

@Composable
fun SoftCard(
    modifier: Modifier = Modifier,
    radius: Dp = TcastRadii.md,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val ext = TcastThemeTokens.colors
    val shape = RoundedCornerShape(radius)
    Surface(
        modifier = modifier
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = ext.cardSurface,
        border = BorderStroke(1.dp, ext.cardBorder),
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content
        )
    }
}

@Composable
fun AccentIconBadge(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    radius: Dp = TcastRadii.sm
) {
    val ext = TcastThemeTokens.colors
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(radius))
            .background(tint.copy(alpha = ext.accentBadgeAlpha)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
fun DeviceCenterPill(
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isDarkSurface: Boolean = false,
    selected: Boolean = false,
    maxWidth: Dp = 152.dp
) {
    val ext = TcastThemeTokens.colors
    val bgColor = when {
        selected -> tint.copy(alpha = ext.accentBadgeAlpha)
        isDarkSurface -> ext.terminalSurface
        else -> ext.cardSurface
    }
    val borderColor = when {
        selected -> tint.copy(alpha = 0.55f)
        isDarkSurface -> ext.terminalBorder
        else -> ext.cardBorder
    }
    val textColor = if (isDarkSurface) Color(0xFFE2E8F0) else ext.textPrimary

    Surface(
        modifier = modifier
            .widthIn(max = maxWidth)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(tint)
            )
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = textColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = "进入设备中心",
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    tint: Color,
    modifier: Modifier = Modifier,
    leadingDot: Boolean = true,
    maxWidth: Dp = 136.dp
) {
    val ext = TcastThemeTokens.colors
    Row(
        modifier = modifier
            .widthIn(max = maxWidth)
            .clip(CircleShape)
            .background(tint.copy(alpha = ext.accentBadgeAlpha))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (leadingDot) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(tint)
            )
        }
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun DsmgrSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = TcastThemeTokens.colors
    Row(
        modifier = modifier
            .selectableGroup()
            .clip(CircleShape)
            .background(ext.subtleSurface)
            .border(1.dp, ext.cardBorder, CircleShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (selected) ext.cardSurface else Color.Transparent)
                    .then(
                        if (selected) Modifier.border(1.dp, ext.cardBorder, CircleShape)
                        else Modifier
                    )
                    .selectable(
                        selected = selected,
                        role = Role.Tab,
                        onClick = { onSelect(index) }
                    )
                    .padding(vertical = 8.dp, horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) ext.primaryBlue else ext.textSecondary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

data class NavTabItem(
    val label: String,
    val icon: ImageVector,
    val accentColor: @Composable () -> Color
)

@Composable
fun FloatingBottomDock(
    items: List<NavTabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    isDarkSurface: Boolean = false
) {
    val ext = TcastThemeTokens.colors
    val surfaceBg = if (isDarkSurface) ext.terminalSurface else ext.dockSurface
    val surfaceBorder = if (isDarkSurface) ext.terminalBorder else ext.cardBorder
    val unselectedTint = if (isDarkSurface) Color(0xFF94A3B8) else ext.textSecondary
    val badgeAlpha = if (isDarkSurface) 0.22f else ext.accentBadgeAlpha
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = surfaceBg,
            border = BorderStroke(1.dp, surfaceBorder),
            shadowElevation = if (ext.isDark || isDarkSurface) 0.dp else 4.dp
        ) {
            Row(
                modifier = Modifier
                    .selectableGroup()
                    .animateContentSize()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { idx, item ->
                    val selected = idx == selectedIndex
                    val rawAccent = item.accentColor()
                    val accent = if (isDarkSurface && !ext.isDark) Color(0xFF38BDF8) else rawAccent
                    Row(
                        modifier = Modifier
                            .heightIn(min = 42.dp)
                            .clip(CircleShape)
                            .background(if (selected) accent.copy(alpha = badgeAlpha) else Color.Transparent)
                            .selectable(
                                selected = selected,
                                role = Role.Tab,
                                onClick = { onSelect(idx) }
                            )
                            .padding(horizontal = if (selected) 13.dp else 11.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = if (selected) accent else unselectedTint,
                            modifier = Modifier.size(20.dp)
                        )
                        if (selected) {
                            Text(
                                text = item.label,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = accent,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DesktopRail(
    items: List<NavTabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    themeToggleIcon: ImageVector,
    statusBadge: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = TcastThemeTokens.colors
    Column(
        modifier = modifier
            .width(216.dp)
            .fillMaxHeight()
            .background(ext.railSurface)
            .border(width = 1.dp, color = ext.cardBorder)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                TcastBrandMark(modifier = Modifier.size(36.dp))
                Column {
                    Text(
                        text = "TcastDeck",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = ext.textPrimary
                    )
                    Text(
                        text = "TCL LAN & Cloud Control",
                        fontSize = 11.sp,
                        color = ext.textSecondary
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            items.forEachIndexed { idx, item ->
                val selected = idx == selectedIndex
                val accent = item.accentColor()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(TcastRadii.sm))
                        .background(if (selected) accent.copy(alpha = ext.accentBadgeAlpha) else Color.Transparent)
                        .clickable { onSelect(idx) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = null,
                        tint = if (selected) accent else ext.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = item.label,
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) accent else ext.textPrimary
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            statusBadge()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(TcastRadii.sm))
                    .background(ext.cardSurface)
                    .border(1.dp, ext.cardBorder, RoundedCornerShape(TcastRadii.sm))
                    .clickable(onClick = onToggleTheme)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = themeToggleIcon,
                    contentDescription = null,
                    tint = ext.primaryBlue,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (isDarkTheme) "切换亮色模式" else "切换暗黑模式",
                    fontSize = 13.sp,
                    color = ext.textPrimary,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
fun TcastBrandMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.clip(RoundedCornerShape(TcastRadii.xs))) {
        val w = size.width
        val h = size.height
        // Map the 72x72 active adaptive-icon viewport (18..90) onto the full square brand mark
        val s = minOf(w, h) / 72f
        fun px(v: Float) = (v - 18f) * s

        // Background gradient matching launcher icon
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF1E3A8A), Color(0xFF1D4ED8), Color(0xFF0E7490)),
                start = Offset(0f, 0f),
                end = Offset(w, h)
            )
        )

        // TV Deck card (centered with balanced padding)
        drawRoundRect(
            color = Color(0xFFE6EFFD),
            topLeft = Offset(px(27.5f), px(32.5f)),
            size = Size(47f * s, 35f * s),
            cornerRadius = CornerRadius(8f * s, 8f * s)
        )
        // Lower white sheet covering bottom corners of header strip
        drawRoundRect(
            color = Color(0xFFFFFFFF),
            topLeft = Offset(px(27.5f), px(40f)),
            size = Size(47f * s, 27.5f * s),
            cornerRadius = CornerRadius(6.5f * s, 6.5f * s)
        )

        // Pill TV stand
        drawRoundRect(
            color = Color(0xFFE9F0FD),
            topLeft = Offset(px(41f), px(71.4f)),
            size = Size(16f * s, 3.2f * s),
            cornerRadius = CornerRadius(1.6f * s, 1.6f * s)
        )

        // Cast dot + two arcs
        val origin = Offset(px(35.5f), px(60.5f))
        drawCircle(color = Color(0xFF1D4ED8), radius = 2.6f * s, center = origin)
        drawArc(
            color = Color(0xFF1D4ED8),
            startAngle = -90f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(origin.x - 8.4f * s, origin.y - 8.4f * s),
            size = Size(16.8f * s, 16.8f * s),
            style = Stroke(width = 2.7f * s, cap = StrokeCap.Round)
        )
        drawArc(
            color = Color(0xFF0E7490),
            startAngle = -90f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(origin.x - 14.6f * s, origin.y - 14.6f * s),
            size = Size(29.2f * s, 29.2f * s),
            style = Stroke(width = 2.7f * s, cap = StrokeCap.Round)
        )

        // Floating D-pad wheel badge
        val wheelCenter = Offset(px(68.5f), px(62.5f))
        drawCircle(color = Color(0xFF0F1B33), radius = 12f * s, center = wheelCenter)
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF6D28D9), Color(0xFF1D4ED8), Color(0xFF06B6D4)),
                start = Offset(wheelCenter.x - 10.2f * s, wheelCenter.y - 10.2f * s),
                end = Offset(wheelCenter.x + 10.2f * s, wheelCenter.y + 10.2f * s)
            ),
            radius = 10.2f * s,
            center = wheelCenter
        )
        drawCircle(color = Color.White, radius = 2.9f * s, center = wheelCenter)
        drawCircle(color = Color(0xFF1D4ED8), radius = 1.2f * s, center = wheelCenter)
    }
}
