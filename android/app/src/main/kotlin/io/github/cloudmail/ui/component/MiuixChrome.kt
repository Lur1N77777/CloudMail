package io.github.cloudmail.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SearchBar
import top.yukonga.miuix.kmp.basic.SearchBarDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRowDefaults
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Next
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import java.util.concurrent.ConcurrentHashMap

private val symbolVectors = ConcurrentHashMap<VariableSymbol, ImageVector>()

val VariableSymbol.imageVector: ImageVector
    get() = symbolVectors.computeIfAbsent(this) { it.toImageVector() }

val LocalRootBottomBarPadding = staticCompositionLocalOf { 0.dp }
val LocalBarBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

@Composable
fun BarBlurHost(content: @Composable () -> Unit) {
    val surfaceColor = MiuixTheme.colorScheme.surface
    val backdrop = if (isRuntimeShaderSupported()) {
        rememberLayerBackdrop(backgroundColor = surfaceColor)
    } else {
        null
    }
    CompositionLocalProvider(LocalBarBackdrop provides backdrop) {
        Box(modifier = Modifier.fillMaxSize()) {
            content()
        }
    }
}

@Composable
fun BarBackdropContent(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val backdrop = LocalBarBackdrop.current
    val capture = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier
    Box(modifier = modifier.then(capture)) {
        content()
    }
}

private class SolidTintBackdrop(private val color: Color) : Backdrop {
    override val isCoordinatesDependent: Boolean = false
    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
        downscaleFactor: Float,
    ) {
        drawRect(color)
    }
}

@Composable
fun CloudTopAppBar(
    title: String,
    largeTitle: String = title,
    subtitle: String = "",
    scrollBehavior: ScrollBehavior? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
    expandable: Boolean = true,
) {
    val backdrop = LocalBarBackdrop.current
    val scrolled by remember(scrollBehavior) {
        derivedStateOf { (scrollBehavior?.state?.contentOffset ?: 0f) < 0f }
    }
    val band = GlassTopAppBarDefaults.bandBrush(MiuixTheme.colorScheme.surface)
    GlassTopAppBar(
        title = title,
        largeTitle = largeTitle,
        subtitle = subtitle,
        isContentScrolled = scrolled,
        modifier = if (backdrop == null) Modifier.background(band) else Modifier,
        progressiveBlur = backdrop != null,
        backdrop = backdrop,
        bandBrush = band,
        bandOverhang = 6.dp,
        scrollBehavior = scrollBehavior,
        navigationIcon = navigationIcon,
        actions = actions,
        bottomContent = bottomContent,
        expandable = expandable,
    )
}

@Composable
fun CloudTopBarIconButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (enabled) {
        GlassIconButton(onClick = onClick, modifier = modifier, content = content)
    } else {
        IconButton(
            onClick = onClick,
            modifier = modifier.size(GlassTopAppBarDefaults.ButtonSize),
            enabled = false,
        ) {
            content()
        }
    }
}

@Composable
fun CloudSegmentedTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val backdrop = LocalBarBackdrop.current
    val tint = MiuixTheme.colorScheme.surface
    val fallbackBackdrop = remember(tint) { SolidTintBackdrop(tint) }
    val trackModifier = modifier.glassPanel(
        backdrop = backdrop,
        shape = GlassSegmentedTabRowDefaults.shape(),
        material = GlassSegmentedTabRowDefaults.material(),
        stroke = GlassSegmentedTabRowDefaults.stroke().takeIf { backdrop != null },
        shadow = GlassShadows.Float,
        shading = false,
    )
    GlassSegmentedTabRow(
        tabs = tabs,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        backdrop = fallbackBackdrop,
        surfaceAlpha = 0f,
        shadow = null,
        trackColor = if (backdrop != null) Color.Transparent else GlassSegmentedTabRowDefaults.restingTrackColor(),
        modifier = trackModifier,
    )
}

@Composable
fun CloudSearchField(
    label: String,
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val backdrop = LocalBarBackdrop.current
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val keyboardController = LocalSoftwareKeyboardController.current
    var expanded by remember { mutableStateOf(false) }
    val pillShape = remember { GlassShape(SearchBarDefaults.InputFieldMinHeight / 2, smoothing = 0f) }

    SearchBar(
        modifier = modifier.fillMaxWidth(),
        insideMargin = androidx.compose.ui.unit.DpSize.Zero,
        expanded = expanded,
        onExpandedChange = { expanded = it },
        inputField = {
            InputField(
                query = query,
                onQueryChange = onQueryChange,
                onSearch = { keyboardController?.hide() },
                expanded = expanded,
                onExpandedChange = { expanded = it },
                label = label,
                color = Color.Transparent,
                modifier = Modifier.glassPanel(
                    backdrop = backdrop,
                    shape = pillShape,
                    material = GlassMaterials.puredThinGlass(isDark),
                    stroke = GlassEdgeStrokes.forTheme(isDark).takeIf { backdrop != null },
                    shadow = GlassShadows.Float,
                    shading = false,
                    fallback = Modifier.clip(pillShape).background(MiuixTheme.colorScheme.surfaceContainerHigh),
                ),
            )
        },
        outsideEndAction = {
            Box(
                modifier = Modifier
                    .padding(start = 4.dp, end = 8.dp)
                    .sizeIn(minWidth = 48.dp, minHeight = SearchBarDefaults.InputFieldMinHeight)
                    .clickable(interactionSource = null, indication = null, role = Role.Button) {
                        expanded = false
                        onQueryChange("")
                        keyboardController?.hide()
                    },
                contentAlignment = Alignment.CenterEnd,
            ) {
                Text("取消", color = MiuixTheme.colorScheme.primary)
            }
        },
    ) {}
}

@Composable
fun CloudCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = CardDefaults.CornerRadius,
    insideMargin: PaddingValues = CardDefaults.InsideMargin,
    colors: CardColors = CardDefaults.defaultColors(),
    pressFeedbackType: PressFeedbackType = PressFeedbackType.None,
    showIndication: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier,
        cornerRadius = cornerRadius,
        insideMargin = insideMargin,
        colors = colors,
        pressFeedbackType = pressFeedbackType,
        showIndication = showIndication,
        onClick = onClick,
        onLongPress = onLongPress,
        content = content,
    )
}

@Composable
fun CloudSectionTitle(title: String) {
    SmallTitle(
        text = title,
        modifier = Modifier.padding(top = 4.dp),
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
    )
}

@Composable
fun CloudSettingsRow(
    title: String,
    summary: String? = null,
    icon: ImageVector? = null,
    showArrow: Boolean = true,
    endContent: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    BasicComponent(
        title = title,
        summary = summary,
        startAction = icon?.let { img ->
            {
                Icon(
                    imageVector = img,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 14.dp).size(22.dp),
                    tint = MiuixTheme.colorScheme.onBackground,
                )
            }
        },
        endActions = {
            if (endContent != null) {
                endContent()
            } else if (showArrow) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Next.imageVector,
                    contentDescription = null,
                    modifier = Modifier.size(width = 10.dp, height = 16.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        },
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        onClick = onClick,
    )
}

@Composable
fun CloudChip(
    label: String,
    selected: Boolean,
    accentColor: Color = MiuixTheme.colorScheme.primary,
    onClick: () -> Unit,
) {
    val bg = if (selected) accentColor else MiuixTheme.colorScheme.surfaceContainerHigh
    val fg = if (selected) Color.White else MiuixTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
        )
    }
}

@Suppress("DEPRECATION")
@Composable
fun CloudTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    useLabelAsPlaceholder: Boolean = true,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = label,
        useLabelAsPlaceholder = useLabelAsPlaceholder,
        enabled = enabled,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
    )
}
