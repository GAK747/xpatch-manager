package io.xpatch.data

import android.content.Context
import io.xpatch.patch.PatchService
import io.xpatch.patch.SilentInstaller

class ManagerServices(appContext: Context) {

    private val baseContext: Context = appContext.applicationContext

    @Volatile
    var context: Context = AppLanguage.localizedContext(baseContext)
        private set

    init {
        io.xpatch.patch.ShizukuBridge.init(context)
    }

    val registry: ShellRegistry = ShellRegistry(context)

    @Volatile
    var files: ShellFiles = ShellFiles(context, registry)
        private set

    @Volatile
    var commands: ShellCommands = ShellCommands(context, registry)
        private set

    val repository: ManagerRepository = ManagerRepository(context)

    val settingsStore: SettingsStore = SettingsStore(context)

    @Volatile
    var repoStore: RepoStore = RepoStore(context)
        private set

    @Volatile
    var backupArchive: BackupArchive = BackupArchive(context)
        private set

    @Volatile
    var exportStore: ExportStore = ExportStore(context)
        private set

    @Volatile
    var patchService: PatchService = PatchService(context)
        private set

    @Volatile
    var signatureStore: SignatureStore = SignatureStore(context)
        private set

    @Volatile
    var historyStore: PatchHistoryStore = PatchHistoryStore(context)
        private set

    val selectionStore: UserSelectionStore = UserSelectionStore(context)

    @Volatile
    var userPackages: UserPackages = UserPackages(commands, context.packageManager)
        private set

    @Volatile
    var scopeWriter: ScopeFileWriter = ScopeFileWriter(context, this)
        private set

    @Volatile
    var installer: SilentInstaller = SilentInstaller(context, this)
        private set

    fun scopeStoreOf(userId: Int): ScopeStore = ScopeStore(context, userId)

    private fun refreshLocale() {
        val localized = AppLanguage.localizedContext(baseContext)
        context = localized
        files = ShellFiles(localized, registry)
        commands = ShellCommands(localized, registry)
        repoStore = RepoStore(localized)
        backupArchive = BackupArchive(localized)
        exportStore = ExportStore(localized)
        patchService = PatchService(localized)
        signatureStore = SignatureStore(localized)
        historyStore = PatchHistoryStore(localized)
        userPackages = UserPackages(commands, localized.packageManager)
        scopeWriter = ScopeFileWriter(localized, this)
        installer = SilentInstaller(localized, this)
    }

    companion object {
        @Volatile
        private var shared: ManagerServices? = null

        fun of(context: Context): ManagerServices {
            val app = context.applicationContext
            shared?.let { return it }
            return synchronized(this) {
                shared ?: ManagerServices(app).also { shared = it }
            }
        }

        fun reset() {
            synchronized(this) { shared?.refreshLocale() }
        }
    }
}
