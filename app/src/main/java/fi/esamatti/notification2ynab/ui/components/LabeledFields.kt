package fi.esamatti.notification2ynab.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Width of the label column in [LabeledValue], wide enough for "Category" and "Message". */
val LabelColumnWidth: Dp = 76.dp

/**
 * Titled group of [LabeledValue] rows. Used in History and rule-test cards so that every value
 * says what it is (notification text vs. the YNAB transaction it became), since the app is used
 * rarely and should not rely on users remembering the layout.
 *
 * @param containerColor optional tinted background; `null` draws only the title and rows.
 */
@Composable
fun LabeledSection(
    title: String,
    modifier: Modifier = Modifier,
    containerColor: Color? = null,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    content: @Composable ColumnScope.() -> Unit,
) {
    val body: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (containerColor != null) Modifier.padding(12.dp) else Modifier),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (containerColor != null) {
                    contentColor.copy(alpha = 0.8f)
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.padding(bottom = 2.dp),
            )
            content()
        }
    }
    if (containerColor != null) {
        Surface(
            color = containerColor,
            contentColor = contentColor,
            shape = MaterialTheme.shapes.small,
            modifier = modifier.fillMaxWidth(),
        ) { body() }
    } else {
        Column(modifier = modifier.fillMaxWidth()) { body() }
    }
}

/**
 * One "Label  value" row with a fixed-width, muted label column so values line up. Blank values
 * render as an em dash so a missing field is visibly missing rather than silently omitted.
 */
@Composable
fun LabeledValue(
    label: String,
    value: String?,
    modifier: Modifier = Modifier,
    maxLines: Int = 2,
    valueStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    valueColor: Color = Color.Unspecified,
    valueWeight: FontWeight? = null,
) {
    val isBlank = value.isNullOrBlank()
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .width(LabelColumnWidth)
                .padding(top = 2.dp),
        )
        Text(
            text = if (isBlank) "—" else value.orEmpty(),
            style = valueStyle,
            color = if (isBlank) MaterialTheme.colorScheme.onSurfaceVariant else valueColor,
            fontWeight = valueWeight,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
