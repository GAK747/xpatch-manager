package io.xpatch.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import io.xpatch.R
import io.xpatch.data.LogFilterLevel
import io.xpatch.data.LogLimitMode
import io.xpatch.data.ManagerSettings
import io.xpatch.data.RuntimeLogStore
import io.xpatch.data.SettingsStore
import io.xpatch.ui.components.DialogAction
import io.xpatch.ui.components.SettingGroup
import io.xpatch.ui.components.SettingItem
import io.xpatch.ui.components.SettingSelectRow
import io.xpatch.ui.components.SettingSwitchItem
import io.xpatch.ui.components.XPatchDialog
import io.xpatch.ui.format.readableSize
import io.xpatch.ui.format.tabularNumbers
import io.xpatch.ui.theme.Space
import io.xpatch.ui.util.LocalTopBarPadding
import io.xpatch.ui.util.rememberListBottomPadding
import io.xpatch.ui.util.rememberPageScrollState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class LogNumberSetting {
    FILE_SIZE,
    TOTAL_SIZE,
    ENTRY_COUNT,
    FILE_COUNT,
}

@Composable
internal fun LogSettingsScreen(
    settings: ManagerSettings,
    onSettingsChange: (ManagerSettings) -> Unit,
) {
    val context = LocalContext.current
    var numberSetting by remember { mutableStateOf<LogNumberSetting?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    val usage by produceState<Pair<Int, Long>?>(null, context) {
        value = withContext(Dispatchers.IO) {
            val store = RuntimeLogStore(context = context.applicationContext)
            val files = store.listLocalFiles(emptyList()).first
            files.size to files.sumOf { it.size }
        }
    }
    val usageText = usage?.let { (files, bytes) ->
        if (files == 0) {
            stringResource(R.string.log_settings_usage_empty)
        } else {
            stringResource(R.string.log_settings_usage_value, files, readableSize(bytes))
        }
    }

    LazyColumn(
        state = rememberPageScrollState(),
        contentPadding = PaddingValues(
            top = LocalTopBarPadding.current + Space.s,
            bottom = rememberListBottomPadding(true),
        ),
    ) {
        item {
            SettingGroup(stringResource(R.string.log_settings_group_write)) {
                SettingSwitchItem(
                    title = stringResource(R.string.log_settings_enabled),
                    subtitle = stringResource(R.string.log_settings_enabled_sub),
                    checked = settings.logEnabled,
                    onCheckedChange = { onSettingsChange(settings.copy(logEnabled = it)) },
                )
                SettingSelectRow(
                    title = stringResource(R.string.log_settings_level_filter),
                    subtitle = stringResource(R.string.log_settings_level_filter_sub),
                    options = LogFilterLevel.entries.map { stringResource(it.labelRes) },
                    selectedIndex = settings.logLevelFilter.index,
                    enabled = settings.logEnabled,
                    onSelect = { onSettingsChange(settings.copy(logLevelFilter = LogFilterLevel.of(it))) },
                )
                SettingSelectRow(
                    title = stringResource(R.string.log_settings_file_size),
                    subtitle = stringResource(R.string.log_settings_file_size_sub),
                    options = presetFileSizeOptions(),
                    selectedIndex = fileSizeSelectedIndex(settings.logFileSizeLimitMb),
                    enabled = settings.logEnabled,
                    onSelect = { index ->
                        if (index < FILE_SIZE_PRESETS.size) {
                            onSettingsChange(settings.copy(logFileSizeLimitMb = FILE_SIZE_PRESETS[index]))
                        } else {
                            numberSetting = LogNumberSetting.FILE_SIZE
                        }
                    },
                )
            }
        }
        item {
            SettingGroup(stringResource(R.string.log_settings_group_limit)) {
                SettingSelectRow(
                    title = stringResource(R.string.log_settings_limit_mode),
                    subtitle = stringResource(R.string.log_settings_limit_mode_sub),
                    options = LogLimitMode.entries.map { stringResource(it.labelRes) },
                    selectedIndex = settings.logLimitMode.index,
                    onSelect = { onSettingsChange(settings.copy(logLimitMode = LogLimitMode.of(it))) },
                )
                if (settings.logLimitMode == LogLimitMode.TOTAL_SIZE) {
                    SettingSelectRow(
                        title = stringResource(R.string.log_settings_total_size),
                        options = presetTotalSizeOptions(),
                        selectedIndex = totalSizeSelectedIndex(settings.logTotalSizeLimitMb),
                        onSelect = { index ->
                            if (index < TOTAL_SIZE_PRESETS.size) {
                                onSettingsChange(settings.copy(logTotalSizeLimitMb = TOTAL_SIZE_PRESETS[index]))
                            } else {
                                numberSetting = LogNumberSetting.TOTAL_SIZE
                            }
                        },
                    )
                } else if (settings.logLimitMode == LogLimitMode.ENTRY_COUNT) {
                    SettingSelectRow(
                        title = stringResource(R.string.log_settings_entry_limit),
                        options = presetEntryOptions(),
                        selectedIndex = entrySelectedIndex(settings.logEntryLimit),
                        onSelect = { index ->
                            if (index < ENTRY_PRESETS.size) {
                                onSettingsChange(settings.copy(logEntryLimit = ENTRY_PRESETS[index]))
                            } else {
                                numberSetting = LogNumberSetting.ENTRY_COUNT
                            }
                        },
                    )
                } else if (settings.logLimitMode == LogLimitMode.FILE_COUNT) {
                    SettingSelectRow(
                        title = stringResource(R.string.log_settings_file_count_limit),
                        options = presetFileCountOptions(),
                        selectedIndex = fileCountSelectedIndex(settings.logFileCountLimit),
                        onSelect = { index ->
                            if (index < FILE_COUNT_PRESETS.size) {
                                onSettingsChange(settings.copy(logFileCountLimit = FILE_COUNT_PRESETS[index]))
                            } else {
                                numberSetting = LogNumberSetting.FILE_COUNT
                            }
                        },
                    )
                }
            }
        }
        item {
            SettingGroup(stringResource(R.string.log_settings_group_storage)) {
                SettingItem(
                    title = stringResource(R.string.log_settings_usage),
                    value = usageText,
                )
                SettingItem(
                    title = stringResource(R.string.log_settings_reset),
                    onClick = { confirmReset = true },
                )
            }
        }
    }

    numberSetting?.let { setting ->
        LogNumberDialog(
            setting = setting,
            current = currentNumber(settings, setting),
            onDismiss = { numberSetting = null },
            onConfirm = { value ->
                numberSetting = null
                onSettingsChange(applyNumber(settings, setting, value))
            },
        )
    }

    if (confirmReset) {
        XPatchDialog(
            onDismiss = { confirmReset = false },
            title = stringResource(R.string.log_settings_reset_title),
            actions = listOf(
                DialogAction(stringResource(R.string.action_cancel), onClick = { confirmReset = false }),
                DialogAction(stringResource(R.string.log_settings_reset)) {
                    confirmReset = false
                    onSettingsChange(
                        settings.copy(
                            logEnabled = true,
                            logLevelFilter = LogFilterLevel.ALL,
                            logFileSizeLimitMb = SettingsStore.LOG_FILE_SIZE_DEFAULT,
                            logLimitMode = LogLimitMode.UNLIMITED,
                            logTotalSizeLimitMb = SettingsStore.LOG_TOTAL_SIZE_DEFAULT,
                            logEntryLimit = SettingsStore.LOG_ENTRY_LIMIT_DEFAULT,
                            logFileCountLimit = SettingsStore.LOG_FILE_COUNT_DEFAULT,
                        ),
                    )
                },
            ),
        ) {
            Text(
                stringResource(R.string.log_settings_reset_message),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

private val FILE_SIZE_PRESETS = listOf(4, 16, 64)
private val TOTAL_SIZE_PRESETS = listOf(64, 256, 1024)
private val ENTRY_PRESETS = listOf(10000, 50000, 200000)
private val FILE_COUNT_PRESETS = listOf(100, 500, 2000)

private fun fileSizeSelectedIndex(value: Int): Int = FILE_SIZE_PRESETS.indexOf(value).let { if (it < 0) FILE_SIZE_PRESETS.size else it }

private fun totalSizeSelectedIndex(value: Int): Int = TOTAL_SIZE_PRESETS.indexOf(value).let { if (it < 0) TOTAL_SIZE_PRESETS.size else it }

private fun entrySelectedIndex(value: Int): Int = ENTRY_PRESETS.indexOf(value).let { if (it < 0) ENTRY_PRESETS.size else it }

private fun fileCountSelectedIndex(value: Int): Int = FILE_COUNT_PRESETS.indexOf(value).let { if (it < 0) FILE_COUNT_PRESETS.size else it }

@Composable
private fun presetFileSizeOptions(): List<String> =
    FILE_SIZE_PRESETS.map { stringResource(R.string.log_settings_mb_value, it) } + stringResource(R.string.log_settings_custom)

@Composable
private fun presetTotalSizeOptions(): List<String> =
    TOTAL_SIZE_PRESETS.map { stringResource(R.string.log_settings_mb_value, it) } + stringResource(R.string.log_settings_custom)

@Composable
private fun presetEntryOptions(): List<String> =
    ENTRY_PRESETS.map { stringResource(R.string.log_settings_entries_value, it) } + stringResource(R.string.log_settings_custom)

@Composable
private fun presetFileCountOptions(): List<String> =
    FILE_COUNT_PRESETS.map { stringResource(R.string.log_settings_files_value, it) } + stringResource(R.string.log_settings_custom)

private fun currentNumber(settings: ManagerSettings, setting: LogNumberSetting): Int = when (setting) {
    LogNumberSetting.FILE_SIZE -> settings.logFileSizeLimitMb
    LogNumberSetting.TOTAL_SIZE -> settings.logTotalSizeLimitMb
    LogNumberSetting.ENTRY_COUNT -> settings.logEntryLimit
    LogNumberSetting.FILE_COUNT -> settings.logFileCountLimit
}

private fun applyNumber(settings: ManagerSettings, setting: LogNumberSetting, value: Int): ManagerSettings = when (setting) {
    LogNumberSetting.FILE_SIZE -> settings.copy(logFileSizeLimitMb = value)
    LogNumberSetting.TOTAL_SIZE -> settings.copy(logTotalSizeLimitMb = value)
    LogNumberSetting.ENTRY_COUNT -> settings.copy(logEntryLimit = value)
    LogNumberSetting.FILE_COUNT -> settings.copy(logFileCountLimit = value)
}

private fun numberRange(setting: LogNumberSetting): IntRange = when (setting) {
    LogNumberSetting.FILE_SIZE -> SettingsStore.LOG_FILE_SIZE_MIN..SettingsStore.LOG_FILE_SIZE_MAX
    LogNumberSetting.TOTAL_SIZE -> SettingsStore.LOG_TOTAL_SIZE_MIN..SettingsStore.LOG_TOTAL_SIZE_MAX
    LogNumberSetting.ENTRY_COUNT -> SettingsStore.LOG_ENTRY_LIMIT_MIN..SettingsStore.LOG_ENTRY_LIMIT_MAX
    LogNumberSetting.FILE_COUNT -> SettingsStore.LOG_FILE_COUNT_MIN..SettingsStore.LOG_FILE_COUNT_MAX
}

@Composable
private fun LogNumberDialog(
    setting: LogNumberSetting,
    current: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val textState = rememberTextFieldState(current.toString())
    val text = textState.text.toString()
    val parsed = text.trim().toIntOrNull()
    val range = numberRange(setting)
    val valid = parsed != null && parsed in range
    val title = when (setting) {
        LogNumberSetting.FILE_SIZE -> stringResource(R.string.log_settings_file_size)
        LogNumberSetting.TOTAL_SIZE -> stringResource(R.string.log_settings_total_size)
        LogNumberSetting.ENTRY_COUNT -> stringResource(R.string.log_settings_entry_limit)
        LogNumberSetting.FILE_COUNT -> stringResource(R.string.log_settings_file_count_limit)
    }
    XPatchDialog(
        onDismiss = onDismiss,
        title = title,
        actions = listOf(
            DialogAction(stringResource(R.string.action_cancel), onClick = onDismiss),
            DialogAction(stringResource(R.string.action_confirm), enabled = valid) { parsed?.let(onConfirm) },
        ),
    ) {
        MiuixTextField(
            state = textState,
            modifier = Modifier.fillMaxWidth(),
            label = "${range.first} - ${range.last}",
            useLabelAsPlaceholder = true,
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            inputTransformation = InputTransformation {
                val original = asCharSequence().toString()
                val digits = original.filter { it.isDigit() }
                if (digits != original) replace(0, length, digits)
            },
        )
        Spacer(Modifier.height(Space.s))
        Text(
            stringResource(R.string.log_settings_range, range.first, range.last),
            style = MiuixTheme.textStyles.footnote2.tabularNumbers(),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}
