package com.renx86.gdlapp.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---- NEOBRUTALISM COLORS ----
val NeoBackground: Color @Composable get() = NeoTheme.colors.background
val NeoYellow: Color @Composable get() = NeoTheme.colors.yellow
val NeoPink: Color @Composable get() = NeoTheme.colors.pink
val NeoBlue: Color @Composable get() = NeoTheme.colors.blue
val NeoGreen: Color @Composable get() = NeoTheme.colors.green
val NeoOrange: Color @Composable get() = NeoTheme.colors.orange
val NeoPurple: Color
    @Composable get() = when {
        NeoTheme.colors.isMonochrome -> NeoTheme.colors.yellow
        NeoTheme.colors.isDark -> Color(0xFFB794F4)
        else -> Color(0xFFD8B4FE)
    }
val NeoBorder: Color @Composable get() = NeoTheme.colors.border
val NeoText: Color @Composable get() = NeoTheme.colors.text
val NeoTextSecondary: Color @Composable get() = NeoTheme.colors.textSecondary
val NeoOnAccent: Color @Composable get() = NeoTheme.colors.onAccent

// ---- MODIFIER FOR THE HARD SHADOW & BORDER ----
@Composable
fun Modifier.neoBrutalist(
    backgroundColor: Color,
    borderWidth: Dp = 3.dp,
    shadowOffset: Dp = 6.dp,
    shadowColor: Color? = null
): Modifier {
    val actualShadowColor = shadowColor ?: NeoTheme.colors.shadow
    val actualBorderColor = NeoBorder
    return this
        .drawBehind {
            if (shadowOffset > 0.dp) {
                drawRect(
                    color = actualShadowColor,
                    topLeft = Offset(shadowOffset.toPx(), shadowOffset.toPx()),
                    size = size
                )
            }
        }
        .background(backgroundColor)
        .border(borderWidth, actualBorderColor)
}

// ---- CUSTOM NEO BUTTON ----
@Composable
fun NeoButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = NeoYellow,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val targetOffset = if (isPressed && enabled) 6.dp else 0.dp
    val targetShadow = if (!enabled || isPressed) 0.dp else 6.dp

    val offset by animateDpAsState(
        targetValue = targetOffset,
        animationSpec = spring(dampingRatio = 0.4f, stiffness = 800f),
        label = "btnOffset"
    )
    val shadow by animateDpAsState(
        targetValue = targetShadow,
        animationSpec = spring(dampingRatio = 0.4f, stiffness = 800f),
        label = "btnShadow"
    )

    val bgColor by animateColorAsState(
        targetValue = if (enabled) color else NeoTheme.colors.surface,
        animationSpec = tween(150),
        label = "btnBgColor"
    )
    val isSurfaceFill = color == NeoTheme.colors.surface || color == NeoTheme.colors.background
    val labelColor = when {
        !enabled -> NeoTextSecondary
        isSurfaceFill -> NeoText
        else -> NeoOnAccent
    }

    Box(
        modifier = modifier
            .graphicsLayer { alpha = if (enabled) 1f else 0.6f }
            .offset(x = offset, y = offset)
            .neoBrutalist(
                backgroundColor = bgColor,
                shadowOffset = shadow
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .padding(vertical = 16.dp, horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text.uppercase(),
            color = labelColor,
            fontWeight = FontWeight.Black,
            style = MaterialTheme.typography.titleMedium
        )
    }
}

// ---- CUSTOM NEO TEXT FIELD ----
@Composable
fun NeoTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    trailingIcon: @Composable (() -> Unit)? = null,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    var isFocused by remember { mutableStateOf(false) }

    val bgColor by animateColorAsState(
        targetValue = if (isFocused) NeoTheme.colors.yellow else NeoTheme.colors.surface,
        animationSpec = tween(200),
        label = "tfBgColor"
    )
    val shadow by animateDpAsState(
        targetValue = if (isFocused) 8.dp else 6.dp,
        animationSpec = tween(200),
        label = "tfShadow"
    )
    val fgColor = if (isFocused) NeoOnAccent else NeoText
    val placeholderColor = if (isFocused) NeoOnAccent.copy(alpha = 0.65f) else NeoTextSecondary

    Box(
        modifier = modifier
            .neoBrutalist(backgroundColor = bgColor, shadowOffset = shadow)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                maxLines = maxLines,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = fgColor,
                    fontWeight = FontWeight.Bold
                ),
                cursorBrush = SolidColor(fgColor),
                decorationBox = { innerTextField ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (value.isEmpty()) {
                            Text(
                                text = placeholder,
                                color = placeholderColor,
                                fontWeight = FontWeight.Bold,
                                maxLines = maxLines
                            )
                        }
                        innerTextField()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { isFocused = it.isFocused }
            )
            if (trailingIcon != null) {
                Spacer(modifier = Modifier.width(8.dp))
                CompositionLocalProvider(LocalContentColor provides fgColor) {
                    trailingIcon()
                }
            }
        }
    }
}

// ---- COLLAPSIBLE NEO CARD ----
@Composable
fun NeoCollapsibleCard(
    title: String,
    icon: @Composable () -> Unit,
    backgroundColor: Color,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = true,
    titleTrailing: @Composable (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    val chevronRotation by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 250),
        label = "chevron"
    )
    val isSurfaceFill = backgroundColor == NeoTheme.colors.surface || backgroundColor == NeoTheme.colors.background
    val contentFgColor = if (isSurfaceFill) NeoText else NeoOnAccent

    Box(
        modifier = modifier
            .fillMaxWidth()
            .neoBrutalist(backgroundColor = backgroundColor, shadowOffset = 8.dp)
    ) {
        CompositionLocalProvider(LocalContentColor provides contentFgColor) {
            Column {
                // Header row — always visible, clickable to toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { expanded = !expanded }
                        .semantics {
                            stateDescription = if (expanded) "Expanded" else "Collapsed"
                        }
                        .padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    icon()
                    Spacer(modifier = Modifier.width(8.dp))
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            title,
                            fontWeight = FontWeight.Black,
                            fontSize = 20.sp,
                            color = contentFgColor,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (titleTrailing != null) {
                            Spacer(modifier = Modifier.width(8.dp))
                            titleTrailing()
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "▼",
                        fontSize = 20.sp,
                        color = contentFgColor,
                        modifier = Modifier
                            .graphicsLayer { rotationZ = chevronRotation }
                            .clearAndSetSemantics { }
                    )
                }

                // Animated content area
                androidx.compose.animation.AnimatedVisibility(
                    visible = expanded,
                    enter = androidx.compose.animation.expandVertically(
                        animationSpec = tween(250)
                    ),
                    exit = androidx.compose.animation.shrinkVertically(
                        animationSpec = tween(250)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
                        content = content
                    )
                }
            }
        }
    }
}

// ---- SEGMENTED TOGGLE ----
@Composable
fun <T> NeoSegmentedToggle(
    options: List<T>,
    selectedOption: T,
    onOptionSelected: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { option ->
            val isSelected = option == selectedOption

            val bgColor by animateColorAsState(
                targetValue = if (isSelected) NeoYellow else NeoTheme.colors.surface,
                animationSpec = tween(150),
                label = "toggleBgColor"
            )
            val borderWidth by animateDpAsState(
                targetValue = if (isSelected) 3.dp else 2.dp,
                animationSpec = tween(150),
                label = "toggleBorder"
            )
            val shadowOffset by animateDpAsState(
                targetValue = if (isSelected) 0.dp else 4.dp,
                animationSpec = tween(150),
                label = "toggleShadow"
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .neoBrutalist(
                        backgroundColor = bgColor,
                        borderWidth = borderWidth,
                        shadowOffset = shadowOffset
                    )
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onOptionSelected(option) }
                    )
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label(option),
                    fontWeight = if (isSelected) FontWeight.Black else FontWeight.Bold,
                    fontSize = 12.sp,
                    color = if (isSelected) NeoOnAccent else NeoText
                )
            }
        }
    }
}
