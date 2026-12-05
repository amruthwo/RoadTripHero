// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.ui

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * One line of text that shrinks to fit its space (down to [minSize]) instead of being cut off.
 * For button labels, which have to fit phones held upright as well as tablets.
 */
@Composable
fun FitText(
    text: String,
    modifier: Modifier = Modifier,
    maxSize: TextUnit = 18.sp,
    minSize: TextUnit = 10.sp,
    color: Color = LocalContentColor.current,
    fontWeight: FontWeight? = null,
    style: TextStyle = TextStyle.Default,
) {
    Text(
        text, modifier, color = color, fontWeight = fontWeight, maxLines = 1, softWrap = false,
        textAlign = TextAlign.Center, style = style,
        autoSize = TextAutoSize.StepBased(minFontSize = minSize, maxFontSize = maxSize),
    )
}
