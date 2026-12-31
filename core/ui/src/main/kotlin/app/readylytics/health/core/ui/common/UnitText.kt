package app.readylytics.health.core.ui.common

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.ui.R

/** A value followed by its unit, such as "62 bpm". */
@Composable
fun valueWithUnit(
    value: String,
    @StringRes unitRes: Int,
): String = stringResource(R.string.format_value_with_unit, value, stringResource(unitRes))
