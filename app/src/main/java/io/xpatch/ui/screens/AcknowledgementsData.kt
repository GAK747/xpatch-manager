package io.xpatch.ui.screens

import io.xpatch.R
import io.xpatch.data.UpdateChecker

internal data class AcknowledgementEntry(
    val name: String,
    val metaRes: Int,
    val url: String = "",
    val nameRes: Int = 0,
)

internal object AcknowledgementsData {

    const val FULL_LIST_URL = UpdateChecker.REPO_URL + "/blob/main/docs/ACKNOWLEDGEMENTS.md"

    val entries: List<AcknowledgementEntry> = listOf(
        AcknowledgementEntry(
            "LSPlant",
            R.string.ack_entry_lsplant_meta,
            "https://github.com/LSPosed/LSPlant",
        ),
        AcknowledgementEntry(
            "Dobby",
            R.string.ack_entry_dobby_meta,
            "https://github.com/jmpews/Dobby",
        ),
        AcknowledgementEntry(
            "xDL",
            R.string.ack_entry_xdl_meta,
            "https://github.com/hexhacking/xDL",
        ),
        AcknowledgementEntry(
            "",
            R.string.ack_entry_fpa_meta,
            nameRes = R.string.ack_entry_fpa_name,
        ),
        AcknowledgementEntry(
            "LSPatch",
            R.string.ack_entry_lspatch_meta,
            "https://github.com/LSPosed/LSPatch",
        ),
        AcknowledgementEntry(
            "NPatch",
            R.string.ack_entry_npatch_meta,
            "https://github.com/7723mod/NPatch",
        ),
        AcknowledgementEntry(
            "",
            R.string.ack_entry_androidhiddenapibypass_meta,
            "https://github.com/LSPosed/AndroidHiddenApiBypass",
            nameRes = R.string.ack_entry_androidhiddenapibypass_name,
        ),
        AcknowledgementEntry(
            "",
            R.string.ack_entry_xposedbridge_meta,
            "https://github.com/rovo89/XposedBridge",
            nameRes = R.string.ack_entry_xposedbridge_name,
        ),
        AcknowledgementEntry(
            "libxposed / api",
            R.string.ack_entry_libxposed_meta,
            "https://github.com/LibXposed/api",
        ),
        AcknowledgementEntry(
            "Android Open Source Project",
            R.string.ack_entry_aosp_meta,
            "https://source.android.com/",
        ),
        AcknowledgementEntry(
            "",
            R.string.ack_entry_mtdoc_provider_meta,
            "https://mt2.cn/guide/reverse/inject-documents-provider.html",
            nameRes = R.string.ack_entry_mtdoc_provider_name,
        ),
        AcknowledgementEntry(
            "",
            R.string.ack_entry_androidliquidglass_meta,
            "https://github.com/Kyant0/AndroidLiquidGlass",
            nameRes = R.string.ack_entry_androidliquidglass_name,
        ),
        AcknowledgementEntry(
            "compose-miuix-ui / Miuix",
            R.string.ack_entry_miuix_meta,
            "https://github.com/compose-miuix-ui/miuix",
        ),
        AcknowledgementEntry(
            "",
            R.string.ack_entry_shizuku_meta,
            "https://github.com/RikkaApps/Shizuku",
            nameRes = R.string.ack_entry_shizuku_name,
        ),
        AcknowledgementEntry(
            "apksig",
            R.string.ack_entry_apksig_meta,
            "https://developer.android.com/studio/command-line/apksigner",
        ),
        AcknowledgementEntry(
            "",
            R.string.ack_entry_jetpack_compose_meta,
            "https://developer.android.com/jetpack",
            nameRes = R.string.ack_entry_jetpack_compose_name,
        ),
    )
}
