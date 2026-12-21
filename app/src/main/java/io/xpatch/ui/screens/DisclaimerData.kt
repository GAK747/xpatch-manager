package io.xpatch.ui.screens

import io.xpatch.BuildConfig
import io.xpatch.R

internal data class DisclaimerSection(
    val titleRes: Int,
    val paragraphs: List<Int>,
    val highlight: Boolean = false,
    val formatArg: String? = null,
)

internal object DisclaimerData {

    const val CONTACT = "3069670151@qq.com"

    const val EFFECTIVE = "2026-11-07"

    val sections: List<DisclaimerSection> = listOf(
        DisclaimerSection(
            R.string.disclaimer_sec1_title,
            listOf(
                R.string.disclaimer_sec1_p1,
                R.string.disclaimer_sec1_p2,
            ),
        ),
        DisclaimerSection(
            R.string.disclaimer_sec2_title,
            listOf(
                R.string.disclaimer_sec2_p1,
                R.string.disclaimer_sec2_p2,
            ),
        ),
        DisclaimerSection(
            R.string.disclaimer_sec3_title,
            listOf(
                R.string.disclaimer_sec3_p1,
                R.string.disclaimer_sec3_p2,
            ),
        ),
        DisclaimerSection(
            R.string.disclaimer_sec4_title,
            listOf(
                R.string.disclaimer_sec4_p1,
                R.string.disclaimer_sec4_p2,
            ),
        ),
        DisclaimerSection(
            R.string.disclaimer_sec5_title,
            listOf(
                R.string.disclaimer_sec5_p1,
                R.string.disclaimer_sec5_p2,
            ),
        ),
        DisclaimerSection(
            R.string.disclaimer_sec6_title,
            listOf(
                R.string.disclaimer_sec6_p1,
                R.string.disclaimer_sec6_p2,
                R.string.disclaimer_sec6_p3,
            ),
        ),
        DisclaimerSection(
            R.string.disclaimer_sec7_title,
            listOf(
                R.string.disclaimer_sec7_p1,
                R.string.disclaimer_sec7_p2,
            ),
            highlight = true,
        ),
        DisclaimerSection(
            R.string.disclaimer_sec8_title,
            listOf(
                R.string.disclaimer_sec8_p1,
            ),
        ),
        DisclaimerSection(
            R.string.disclaimer_sec9_title,
            listOf(
                R.string.disclaimer_sec9_p1,
            ),
        ),
        DisclaimerSection(
            R.string.disclaimer_sec10_title,
            listOf(R.string.disclaimer_sec10_p1),
            formatArg = CONTACT,
        ),
    )

    fun versionLine(context: android.content.Context): String =
        context.getString(R.string.disclaimer_version_line, BuildConfig.VERSION_NAME, EFFECTIVE)
}
