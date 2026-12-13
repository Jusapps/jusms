package org.jusapps.jusms.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/**
 * The app's dialog: the same slots as Material's AlertDialog, laid out
 * with more care. The icon sits in a tinted circle, a title under an icon
 * is centred, the body scrolls when long, and the buttons are pills
 * ([ConfirmButton] for the main one).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) {
    val colors = MaterialTheme.colorScheme
    BasicAlertDialog(onDismissRequest = onDismissRequest, modifier = modifier, properties = properties) {
        AppSurface(SurfaceLevel.Dialog) {
            Column(Modifier.padding(start = Space.xl, end = Space.l, top = Space.xl, bottom = Space.l)) {
                if (icon != null) {
                    Box(
                        Modifier.align(Alignment.CenterHorizontally).size(52.dp).clip(CircleShape).background(colors.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) { CompositionLocalProvider(LocalContentColor provides colors.onSecondaryContainer) { icon() } }
                    Spacer(Modifier.height(Space.l))
                }
                if (title != null) {
                    ProvideTextStyle(
                        MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            textAlign = if (icon != null) TextAlign.Center else TextAlign.Start,
                        ),
                    ) {
                        CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
                            Box(Modifier.fillMaxWidth().padding(end = Space.xs), contentAlignment = if (icon != null) Alignment.Center else Alignment.CenterStart) { title() }
                        }
                    }
                    Spacer(Modifier.height(Space.l))
                }
                if (text != null) {
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                        CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant) {
                            Box(Modifier.weight(1f, fill = false).padding(end = Space.xs)) { text() }
                        }
                    }
                }
                Spacer(Modifier.height(Space.l))
                Row(
                    Modifier.align(Alignment.End),
                    horizontalArrangement = Arrangement.spacedBy(Space.m),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}

/** A dialog's main button: filled; red when it deletes or blocks. */
@Composable
fun ConfirmButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = onClick, modifier = modifier, enabled = enabled,
        colors = if (destructive) ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError) else ButtonDefaults.buttonColors(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Space.l, vertical = Space.m),
        content = content,
    )
}
