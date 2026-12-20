package io.xpatch.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import io.xpatch.R
import io.xpatch.data.SignatureStore
import io.xpatch.ui.components.DialogAction
import io.xpatch.ui.components.GroupHeader
import io.xpatch.ui.components.SettingGroup
import io.xpatch.ui.components.XPatchDialog
import io.xpatch.ui.components.rememberSyncedTextFieldState
import io.xpatch.ui.format.tabularNumbers
import io.xpatch.ui.theme.Alpha
import io.xpatch.ui.theme.IconSize
import io.xpatch.ui.theme.ListMetrics
import io.xpatch.ui.theme.PagePad
import io.xpatch.ui.theme.Radius
import io.xpatch.ui.theme.RowMetrics
import io.xpatch.ui.theme.Space
import io.xpatch.ui.theme.StrokeWidth
import io.xpatch.ui.theme.xpShape
import io.xpatch.ui.util.rememberListBottomPadding
import io.xpatch.ui.util.rememberPageScrollState
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowListPopup

private enum class ImportKind { Single, Pair }

private enum class Slot(val labelRes: Int) {
    Keystore(R.string.sig_slot_keystore),
    Cert(R.string.sig_slot_cert),
    PrivateKey(R.string.sig_slot_private_key),
}

private data class StagedFile(val file: File, val name: String)

private sealed class ImportPhase {
    data class Working(val progress: Int, val logs: List<String>) : ImportPhase()
    data class Done(val name: String, val logs: List<String>) : ImportPhase()
    data class Failed(val reason: String, val logs: List<String>) : ImportPhase()
}

@Composable
internal fun SignaturesScreen(
    profiles: List<SignatureStore.Profile>,
    defaultId: String,
    onSelect: (SignatureStore.Profile) -> Unit,
    onDelete: (SignatureStore.Profile) -> Unit,
    onImported: () -> Unit,
) {
    val context = LocalContext.current
    val builtin = profiles.filter { it.kind == SignatureStore.Kind.BUILTIN }
    val custom = profiles.filter { it.kind == SignatureStore.Kind.CUSTOM }

    val store = remember { SignatureStore(context) }
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf<ImportKind?>(null) }
    var staged by remember { mutableStateOf<Map<Slot, StagedFile>>(emptyMap()) }
    var dialogOpen by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf<ImportPhase?>(null) }
    var importName by remember { mutableStateOf("") }
    var importPassword by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }
    var pickTarget by remember { mutableStateOf<Slot?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<SignatureStore.Profile?>(null) }

    fun tmpCopy(uri: Uri): StagedFile? = runCatching {
        val out = File(context.cacheDir, "sig_import_" + System.currentTimeMillis() + "_" + System.nanoTime())
        context.contentResolver.openInputStream(uri)?.use { input ->
            out.outputStream().use { output -> input.copyTo(output) }
        } ?: return null
        var displayName: String? = null
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) displayName = cursor.getString(0)
        }
        StagedFile(
            file = out,
            name = displayName?.takeIf { it.isNotBlank() }
                ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.sig_picked_file),
        )
    }.getOrNull()

    fun requiredSlots(): List<Slot> =
        if (kind == ImportKind.Single) listOf(Slot.Keystore) else listOf(Slot.Cert, Slot.PrivateKey)

    fun missingSlot(): Slot? = requiredSlots().firstOrNull { it !in staged }

    fun resetImport() {
        staged.values.forEach { it.file.delete() }
        staged = emptyMap()
        kind = null
        dialogOpen = false
        phase = null
        importName = ""
        importPassword = ""
        importError = null
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val target = pickTarget
        pickTarget = null
        if (uri == null || target == null) return@rememberLauncherForActivityResult
        scope.launch {
            val copy = withContext(Dispatchers.IO) { tmpCopy(uri) }
            if (copy == null) {
                importError = context.getString(R.string.sig_read_file_failed)
                dialogOpen = true
                return@launch
            }
            kind = if (target == Slot.Keystore) ImportKind.Single else ImportKind.Pair
            staged[target]?.file?.delete()
            staged = staged + (target to copy)
            if (importName.isBlank()) importName = File(copy.name).nameWithoutExtension
            importError = null
            if (phase is ImportPhase.Failed) phase = null
            dialogOpen = true
        }
    }

    fun launchPick(target: Slot) {
        pickTarget = target
        picker.launch(arrayOf("*/*"))
    }

    fun startImport() {
        if (phase is ImportPhase.Working) return
        val name = importName.trim()
        importError = null
        phase = ImportPhase.Working(0, emptyList())
        val password = importPassword
        val files = staged
        scope.launch {
            var logs = emptyList<String>()
            try {
                val profile = withContext(Dispatchers.IO) {
                    store.importSignature(
                        name = name,
                        password = password,
                        singleFile = files[Slot.Keystore]?.file,
                        certFile = files[Slot.Cert]?.file,
                        keyFile = files[Slot.PrivateKey]?.file,
                    ) { stepProgress, line ->
                        withContext(Dispatchers.Main) {
                            logs = logs + line
                            phase = ImportPhase.Working(stepProgress, logs)
                        }
                    }
                }
                files.values.forEach { it.file.delete() }
                staged = emptyMap()
                phase = ImportPhase.Done(profile.name, logs)
                onImported()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                phase = ImportPhase.Failed(
                    e.message?.takeIf { it.isNotBlank() } ?: context.getString(R.string.sig_import_failed),
                    logs,
                )
            }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        state = rememberPageScrollState(),
        contentPadding = PaddingValues(
            top = Space.s,
            bottom = rememberListBottomPadding(false),
        ),
    ) {
        if (builtin.isNotEmpty()) {
            item {
                SettingGroup(stringResource(R.string.sig_group_builtin)) {
                    builtin.forEach { profile ->
                        SignatureRow(profile, profile.id == defaultId, onSelect, null)
                    }
                }
            }
        }
        item {
            GroupHeader(stringResource(R.string.sig_group_custom))
            if (custom.isNotEmpty()) {
                SettingGroup {
                    custom.forEach { profile ->
                        SignatureRow(profile, profile.id == defaultId, onSelect) { pendingDelete = profile }
                    }
                }
            }
            SettingGroup {
                Box {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { if (!dialogOpen) menuOpen = true }
                            .heightIn(min = RowMetrics.singleLine)
                            .padding(horizontal = PagePad.content, vertical = Space.m),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.size(IconSize.medium),
                        )
                        Spacer(Modifier.width(Space.m))
                        Text(
                            text = stringResource(R.string.sig_import_custom),
                            style = MiuixTheme.textStyles.body1,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.primary,
                        )
                    }
                    WindowListPopup(
                        show = menuOpen,
                        onDismissRequest = { menuOpen = false },
                    ) {
                        ListPopupColumn {
                            val options = listOf(
                                DropdownItem(text = stringResource(R.string.sig_import_keystore), summary = "key / p12 / jks / bks"),
                                DropdownItem(text = stringResource(R.string.sig_import_cert_key), summary = "der / pem + pk8"),
                            )
                            options.forEachIndexed { index, item ->
                                DropdownImpl(
                                    item = item,
                                    optionSize = options.size,
                                    isSelected = false,
                                    index = index,
                                    onSelectedIndexChange = {
                                        menuOpen = false
                                        resetImport()
                                        if (index == 0) {
                                            kind = ImportKind.Single
                                            launchPick(Slot.Keystore)
                                        } else {
                                            kind = ImportKind.Pair
                                            launchPick(Slot.Cert)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (dialogOpen) {
        val currentPhase = phase
        val missing = missingSlot()
        val passwordLabel = stringResource(if (kind == ImportKind.Single) R.string.sig_password_file else R.string.sig_password_key)
        val title = when (currentPhase) {
            is ImportPhase.Working -> stringResource(R.string.sig_importing)
            is ImportPhase.Done -> stringResource(R.string.sig_saved)
            is ImportPhase.Failed -> stringResource(R.string.sig_import_failed)
            null -> if (missing != null) {
                stringResource(R.string.sig_pick_slot_title, stringResource(missing.labelRes))
            } else if (kind == ImportKind.Single) {
                stringResource(R.string.sig_import_signature_file)
            } else {
                stringResource(R.string.sig_import_cert_key_title)
            }
        }
        val actions = when (currentPhase) {
            is ImportPhase.Working -> emptyList()
            is ImportPhase.Done -> listOf(
                DialogAction(stringResource(R.string.sig_action_continue_import)) {
                    resetImport()
                    menuOpen = true
                },
                DialogAction(stringResource(R.string.online_action_done)) { resetImport() },
            )
            is ImportPhase.Failed -> listOf(
                DialogAction(stringResource(R.string.action_cancel)) { resetImport() },
                DialogAction(stringResource(R.string.action_retry)) { startImport() },
            )
            null -> if (missing != null) {
                listOf(
                    DialogAction(stringResource(R.string.action_cancel)) { resetImport() },
                    DialogAction(stringResource(R.string.sig_pick_slot_title, stringResource(missing.labelRes))) { launchPick(missing) },
                )
            } else {
                listOf(
                    DialogAction(stringResource(R.string.action_cancel)) { resetImport() },
                    DialogAction(stringResource(R.string.sig_action_import), enabled = importName.isNotBlank()) { startImport() },
                )
            }
        }
        XPatchDialog(
            onDismiss = { resetImport() },
            title = title,
            actions = actions,
            dismissible = currentPhase !is ImportPhase.Working,
        ) {
            when (currentPhase) {
                is ImportPhase.Working -> {
                    ImportProgress(currentPhase.progress)
                    Spacer(Modifier.height(Space.m))
                    ImportLogList(currentPhase.logs)
                }

                is ImportPhase.Done -> {
                    Text(
                        stringResource(R.string.sig_saved_named, currentPhase.name),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(Space.m))
                    ImportProgress(100)
                    Spacer(Modifier.height(Space.m))
                    ImportLogList(currentPhase.logs)
                }

                is ImportPhase.Failed -> {
                    Text(
                        currentPhase.reason,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(Space.m))
                    requiredSlots().forEach { slot ->
                        StagedRow(stringResource(slot.labelRes), staged[slot]) { launchPick(slot) }
                    }
                    Spacer(Modifier.height(Space.s))
                    PasswordField(importPassword, { importPassword = it }, passwordLabel)
                    Spacer(Modifier.height(Space.m))
                    ImportLogList(currentPhase.logs)
                }

                null -> {
                    requiredSlots().forEach { slot ->
                        StagedRow(stringResource(slot.labelRes), staged[slot]) { launchPick(slot) }
                    }
                    if (missing == null) {
                        Spacer(Modifier.height(Space.m))
                        MiuixTextField(
                            state = rememberSyncedTextFieldState(importName) { importName = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = stringResource(R.string.sig_name_label),
                            useLabelAsPlaceholder = true,
                            lineLimits = TextFieldLineLimits.SingleLine,
                        )
                        Spacer(Modifier.height(Space.s))
                        PasswordField(importPassword, { importPassword = it }, passwordLabel)
                        Spacer(Modifier.height(Space.xs))
                        Text(
                            stringResource(if (kind == ImportKind.Single) R.string.sig_format_hint_single else R.string.sig_format_hint_pair),
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    importError?.let { errorText ->
                        Spacer(Modifier.height(Space.s))
                        Text(
                            errorText,
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }

    pendingDelete?.let { profile ->
        XPatchDialog(
            onDismiss = { pendingDelete = null },
            title = stringResource(R.string.sig_delete_title),
            actions = listOf(
                DialogAction(stringResource(R.string.action_cancel)) { pendingDelete = null },
                DialogAction(stringResource(R.string.repo_action_delete), destructive = true) {
                    pendingDelete = null
                    onDelete(profile)
                },
            ),
        ) {
            Text(
                profile.name,
                style = MiuixTheme.textStyles.body2,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(Space.xs))
            Text(
                stringResource(R.string.sig_delete_irreversible),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

private val passwordMask = object : OutputTransformation {
    override fun TextFieldBuffer.transformOutput() {
        val current = asCharSequence()
        if (current.isEmpty()) return
        val masked = StringBuilder(current.length)
        var index = 0
        while (index < current.length) {
            val count = Character.charCount(Character.codePointAt(current, index))
            repeat(count) { masked.append('•') }
            index += count
        }
        replace(0, length, masked)
    }
}

@Composable
private fun PasswordField(value: String, onValueChange: (String) -> Unit, label: String) {
    MiuixTextField(
        state = rememberSyncedTextFieldState(value, onValueChange),
        modifier = Modifier.fillMaxWidth(),
        label = label,
        useLabelAsPlaceholder = true,
        lineLimits = TextFieldLineLimits.SingleLine,
        outputTransformation = passwordMask,
    )
}

@Composable
private fun StagedRow(label: String, staged: StagedFile?, onPick: () -> Unit) {
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MiuixTheme.textStyles.footnote2, color = secondary)
            Spacer(Modifier.height(Space.xxs))
            Text(
                staged?.name ?: stringResource(R.string.logspanel_nothing_selected),
                style = MiuixTheme.textStyles.body2,
                color = if (staged != null) MiuixTheme.colorScheme.onSurface else secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        MiuixTextButton(
            text = stringResource(if (staged == null) R.string.logspanel_select else R.string.sig_reselect),
            onClick = onPick,
            textStyle = MiuixTheme.textStyles.footnote1,
            insideMargin = PaddingValues(horizontal = Space.m, vertical = Space.xs),
        )
    }
}

@Composable
private fun ImportProgress(progress: Int) {
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val value = progress.coerceIn(0, 100)
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LinearProgressIndicator(
            progress = { value / 100f },
            modifier = Modifier
                .weight(1f)
                .height(ListMetrics.progressBarHeight)
                .clip(xpShape(ListMetrics.progressBarHeight / 2)),
            colors = ProgressIndicatorDefaults.progressIndicatorColors(
                foregroundColor = MiuixTheme.colorScheme.primary,
                backgroundColor = secondary.copy(alpha = Alpha.track),
            ),
        )
        Spacer(Modifier.width(Space.m))
        Text(
            value.toString() + "%",
            style = MiuixTheme.textStyles.footnote1.tabularNumbers(),
            fontWeight = FontWeight.SemiBold,
            color = MiuixTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun ImportLogList(logs: List<String>) {
    if (logs.isEmpty()) return
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Column(
        Modifier
            .fillMaxWidth()
            .clip(xpShape(Radius.control))
            .background(secondary.copy(alpha = Alpha.subtleSurface))
            .padding(horizontal = Space.m, vertical = Space.s),
        verticalArrangement = Arrangement.spacedBy(Space.xxs),
    ) {
        logs.forEach { line ->
            Text(line, style = MiuixTheme.textStyles.footnote2, color = secondary)
        }
    }
}

@Composable
internal fun SignatureRow(
    profile: SignatureStore.Profile,
    selected: Boolean,
    onSelect: (SignatureStore.Profile) -> Unit,
    onDelete: (() -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .semantics { this.selected = selected }
            .clickable { onSelect(profile) }
            .heightIn(min = RowMetrics.twoLine)
            .padding(horizontal = PagePad.content, vertical = Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(
            Modifier
                .width(StrokeWidth.indicator)
                .height(IconSize.badge)
                .clip(xpShape(StrokeWidth.indicator / 2))
                .background(if (selected) MiuixTheme.colorScheme.primary else Color.Transparent),
        )
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f)) {
            Text(
                profile.name,
                style = MiuixTheme.textStyles.body1,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Space.xxs))
            Text(
                stringResource(if (profile.kind == SignatureStore.Kind.BUILTIN) R.string.sig_kind_builtin else R.string.sig_kind_custom),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
            )
        }
        if (onDelete != null) {
            MiuixTextButton(
                text = stringResource(R.string.repo_action_delete),
                onClick = { onDelete() },
                colors = ButtonDefaults.textButtonColors(
                    color = Color.Transparent,
                    textColor = MiuixTheme.colorScheme.error,
                ),
                textStyle = MiuixTheme.textStyles.footnote1,
                insideMargin = PaddingValues(horizontal = Space.s, vertical = Space.xs),
            )
        }
    }
}
