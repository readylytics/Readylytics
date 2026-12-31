package app.readylytics.health.core.designsystem

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import app.readylytics.health.core.designsystem.R

@OptIn(ExperimentalTextApi::class)
val GoogleSansFlex =
    FontFamily(
        Font(
            resId = R.font.google_sans_flex,
            weight = FontWeight.Light,
            variationSettings = FontVariation.Settings(FontVariation.weight(300)),
        ),
        Font(
            resId = R.font.google_sans_flex,
            weight = FontWeight.Normal,
            variationSettings = FontVariation.Settings(FontVariation.weight(400)),
        ),
        Font(
            resId = R.font.google_sans_flex,
            weight = FontWeight.Medium,
            variationSettings = FontVariation.Settings(FontVariation.weight(500)),
        ),
        Font(
            resId = R.font.google_sans_flex,
            weight = FontWeight.SemiBold,
            variationSettings = FontVariation.Settings(FontVariation.weight(600)),
        ),
        Font(
            resId = R.font.google_sans_flex,
            weight = FontWeight.Bold,
            variationSettings = FontVariation.Settings(FontVariation.weight(700)),
        ),
    )

/** Heavier cut with rounded terminals, for the emphasized styles: large values, titles and headers. */
@OptIn(ExperimentalTextApi::class)
private val GoogleSansFlexEmphasized =
    FontFamily(
        listOf(FontWeight.Medium, FontWeight.SemiBold).map { weight ->
            Font(
                resId = R.font.google_sans_flex,
                weight = weight,
                variationSettings =
                    FontVariation.Settings(
                        FontVariation.weight(weight.weight),
                        FontVariation.Setting("ROND", 100f),
                    ),
            )
        },
    )

private fun TextStyle.emphasized(weight: FontWeight = FontWeight.Medium): TextStyle =
    copy(fontFamily = GoogleSansFlexEmphasized, fontWeight = weight)

private val defaultTypography = Typography()

val Typography =
    Typography(
        displayLarge = defaultTypography.displayLarge.copy(fontFamily = GoogleSansFlex),
        displayMedium = defaultTypography.displayMedium.copy(fontFamily = GoogleSansFlex),
        displaySmall = defaultTypography.displaySmall.copy(fontFamily = GoogleSansFlex),
        headlineLarge = defaultTypography.headlineLarge.copy(fontFamily = GoogleSansFlex),
        headlineMedium = defaultTypography.headlineMedium.copy(fontFamily = GoogleSansFlex),
        headlineSmall = defaultTypography.headlineSmall.copy(fontFamily = GoogleSansFlex),
        titleLarge = defaultTypography.titleLarge.copy(fontFamily = GoogleSansFlex),
        titleMedium = defaultTypography.titleMedium.copy(fontFamily = GoogleSansFlex),
        titleSmall = defaultTypography.titleSmall.copy(fontFamily = GoogleSansFlex),
        bodyLarge = defaultTypography.bodyLarge.copy(fontFamily = GoogleSansFlex),
        bodyMedium = defaultTypography.bodyMedium.copy(fontFamily = GoogleSansFlex),
        bodySmall = defaultTypography.bodySmall.copy(fontFamily = GoogleSansFlex),
        labelLarge = defaultTypography.labelLarge.copy(fontFamily = GoogleSansFlex),
        labelMedium = defaultTypography.labelMedium.copy(fontFamily = GoogleSansFlex),
        labelSmall = defaultTypography.labelSmall.copy(fontFamily = GoogleSansFlex),
        displayLargeEmphasized = defaultTypography.displayLargeEmphasized.emphasized(),
        displayMediumEmphasized = defaultTypography.displayMediumEmphasized.emphasized(),
        displaySmallEmphasized = defaultTypography.displaySmallEmphasized.emphasized(),
        headlineLargeEmphasized = defaultTypography.headlineLargeEmphasized.emphasized(),
        headlineMediumEmphasized = defaultTypography.headlineMediumEmphasized.emphasized(),
        headlineSmallEmphasized = defaultTypography.headlineSmallEmphasized.emphasized(),
        titleLargeEmphasized = defaultTypography.titleLargeEmphasized.emphasized(),
        titleMediumEmphasized = defaultTypography.titleMediumEmphasized.emphasized(),
        titleSmallEmphasized = defaultTypography.titleSmallEmphasized.emphasized(FontWeight.SemiBold),
        bodyLargeEmphasized = defaultTypography.bodyLargeEmphasized.emphasized(),
        bodyMediumEmphasized = defaultTypography.bodyMediumEmphasized.emphasized(),
        bodySmallEmphasized = defaultTypography.bodySmallEmphasized.emphasized(),
        labelLargeEmphasized = defaultTypography.labelLargeEmphasized.emphasized(FontWeight.SemiBold),
        labelMediumEmphasized = defaultTypography.labelMediumEmphasized.emphasized(FontWeight.SemiBold),
        labelSmallEmphasized = defaultTypography.labelSmallEmphasized.emphasized(FontWeight.SemiBold),
    )
