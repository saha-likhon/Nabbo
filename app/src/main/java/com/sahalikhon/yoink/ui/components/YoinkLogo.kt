package com.sahalikhon.yoink.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.sahalikhon.yoink.R

/** True when the app theme is dark (follows MaterialTheme, incl. manual choice). */
@Composable
fun isYoinkDarkTheme(): Boolean =
    MaterialTheme.colorScheme.background.luminance() < 0.5f

/** Yoink brand mark: orange circle, black robot, download badge. */
@Composable
fun YoinkLogo(size: Dp, modifier: Modifier = Modifier, contentDescription: String? = stringResource(R.string.cd_app_logo)) {
    Image(
        painter = painterResource(R.drawable.yoink_logo),
        contentDescription = contentDescription,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(percent = 24))
    )
}
