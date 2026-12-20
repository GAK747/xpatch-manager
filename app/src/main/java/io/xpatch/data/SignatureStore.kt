package io.xpatch.data

import android.content.Context
import io.xpatch.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class SignatureStore(private val context: Context) {

    enum class Kind { BUILTIN, CUSTOM }

    data class Profile(
        val id: String,
        val name: String,
        val kind: Kind,
        val customFile: String? = null,
        val password: String = "",
        val algorithm: String = "RSA",
    )

    private val prefs = context.getSharedPreferences("signatures", Context.MODE_PRIVATE)

    fun builtinProfiles(): List<Profile> = if (isBuiltinAvailable()) {
        listOf(Profile(id = BUILTIN_XPATCH, name = "XPatch", kind = Kind.BUILTIN))
    } else {
        emptyList()
    }

    fun customProfiles(): List<Profile> {
        val raw = prefs.getString(KEY_PROFILES, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    add(
                        Profile(
                            id = item.getString("id"),
                            name = item.getString("name"),
                            kind = Kind.CUSTOM,
                            customFile = item.optString("file"),
                            password = item.optString("password"),
                            algorithm = item.optString("algorithm", "RSA"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun allProfiles(): List<Profile> = builtinProfiles() + customProfiles()

    fun defaultProfileId(): String = prefs.getString(KEY_DEFAULT, BUILTIN_XPATCH) ?: BUILTIN_XPATCH

    fun setDefaultProfile(id: String) = prefs.edit().putString(KEY_DEFAULT, id).apply()

    fun certificateBytes(profile: Profile): ByteArray? = runCatching {
        if (profile.kind != Kind.BUILTIN) return null
        context.assets.open(CERT_ASSET).use { it.readBytes() }
    }.getOrNull()

    private fun isBuiltinAvailable(): Boolean = runCatching {
        context.assets.open(KEY_ASSET).close()
        context.assets.open(CERT_ASSET).close()
        true
    }.getOrDefault(false)

    fun keyBytes(profile: Profile): ByteArray {
        require(profile.kind == Kind.BUILTIN) { context.getString(R.string.sig_error_builtin_key_only) }
        check(isBuiltinAvailable()) { context.getString(R.string.sig_error_missing_builtin_key, KEY_ASSET) }
        return context.assets.open(KEY_ASSET).use { it.readBytes() }
    }

    fun certBytes(profile: Profile): ByteArray {
        require(profile.kind == Kind.BUILTIN) { context.getString(R.string.sig_error_builtin_cert_only) }
        check(isBuiltinAvailable()) { context.getString(R.string.sig_error_missing_builtin_cert, CERT_ASSET) }
        return context.assets.open(CERT_ASSET).use { it.readBytes() }
    }

    fun defaultProfile(): Profile =
        allProfiles().firstOrNull { it.id == defaultProfileId() } ?: builtinProfiles().first()

    fun exportCustomProfiles(): JSONArray {
        val array = JSONArray()
        customProfiles().forEach { profile ->
            array.put(
                JSONObject().apply {
                    put("id", profile.id)
                    put("name", profile.name)
                    put("password", profile.password)
                    put("algorithm", profile.algorithm)
                    put("file", profile.customFile?.let { File(it).name }.orEmpty())
                },
            )
        }
        return array
    }

    fun customBinFiles(): Map<String, File> = customProfiles()
        .mapNotNull { profile -> profile.customFile?.let { File(it) } }
        .filter { it.isFile }
        .associateBy { it.name }

    fun restoreCustom(profiles: JSONArray, bins: Map<String, ByteArray>): Int {
        val dir = File(context.filesDir, "signatures").apply { mkdirs() }
        val restored = ArrayList<Profile>()
        for (index in 0 until profiles.length()) {
            val item = profiles.optJSONObject(index) ?: continue
            val id = item.optString("id")
            if (id.isBlank()) continue
            val target = File(dir, "$id.bin")
            val fileField = item.optString("file").substringAfterLast('/').removeSuffix(BIN_SUFFIX)
            val bin = bins[id] ?: bins[fileField]
            if (bin != null) {
                runCatching { target.writeBytes(bin) }.getOrElse { continue }
            } else if (!target.isFile) {
                continue
            }
            restored.add(
                Profile(
                    id = id,
                    name = item.optString("name").ifBlank { id },
                    kind = Kind.CUSTOM,
                    customFile = target.absolutePath,
                    password = item.optString("password"),
                    algorithm = item.optString("algorithm").ifBlank { "RSA" },
                ),
            )
        }
        persist(restored)
        val keep = restored.mapNotNullTo(HashSet()) { it.customFile?.let { path -> File(path).name } }
        dir.listFiles { file -> file.isFile && file.name !in keep }?.forEach { it.delete() }
        return restored.size
    }

    fun addCustom(name: String, source: File, password: String, algorithm: String): Profile {
        val dir = File(context.filesDir, "signatures").apply { mkdirs() }
        val id = "custom_" + System.currentTimeMillis()
        val target = File(dir, "$id.bin")
        source.copyTo(target, overwrite = true)

        val profile = Profile(
            id = id,
            name = name,
            kind = Kind.CUSTOM,
            customFile = target.absolutePath,
            password = password,
            algorithm = algorithm,
        )
        save(profile)
        return profile
    }

    fun updateCustom(profile: Profile) = save(profile)

    suspend fun importSignature(
        name: String,
        password: String,
        singleFile: File?,
        certFile: File?,
        keyFile: File?,
        onStep: suspend (Int, String) -> Unit,
    ): Profile {
        val dir = File(context.filesDir, "signatures").apply { mkdirs() }
        val id = "custom_" + System.currentTimeMillis()
        val target = File(dir, "$id.bin")
        try {
            val algorithm: String
            if (singleFile != null) {
                onStep(10, context.getString(R.string.sig_step_read_keystore))
                val loaded = loadKeyStore(singleFile, password)
                    ?: throw IllegalArgumentException(context.getString(R.string.sig_error_wrong_password_or_format))
                onStep(35, context.getString(R.string.sig_step_keystore_opened, loaded.type))
                val (key, cert) = loaded.aliases().toList().firstNotNullOfOrNull { candidate ->
                    val candidateKey = runCatching {
                        loaded.getKey(candidate, password.toCharArray())
                    }.getOrNull() as? java.security.PrivateKey
                    val candidateCert = runCatching {
                        loaded.getCertificate(candidate)
                    }.getOrNull() as? java.security.cert.X509Certificate
                    if (candidateKey != null && candidateCert != null) candidateKey to candidateCert else null
                } ?: throw IllegalArgumentException(context.getString(R.string.sig_error_no_private_key_entry))
                onStep(60, context.getString(R.string.sig_step_password_verified))
                verifyKeyCertMatch(key, cert)
                onStep(80, context.getString(R.string.sig_step_key_cert_matched))
                singleFile.copyTo(target, overwrite = true)
                algorithm = cert.publicKey.algorithm
            } else if (certFile != null && keyFile != null) {
                onStep(10, context.getString(R.string.sig_step_read_cert_key))
                val certData = certFile.readBytes()
                val cert = runCatching {
                    java.security.cert.CertificateFactory
                        .getInstance("X.509")
                        .generateCertificate(certData.inputStream()) as java.security.cert.X509Certificate
                }.getOrElse {
                    throw IllegalArgumentException(context.getString(R.string.sig_error_cert_parse_failed))
                }
                onStep(30, context.getString(R.string.sig_step_cert_parsed))
                val keyData = keyFile.readBytes()
                val sanitized = stripPemHeader(keyData)
                val key = parsePrivateKey(sanitized, cert.publicKey.algorithm, password)
                onStep(50, context.getString(R.string.sig_step_key_parsed))
                verifyKeyCertMatch(key, cert)
                onStep(70, context.getString(R.string.sig_step_key_cert_matched))
                val created = java.security.KeyStore.getInstance("PKCS12")
                created.load(null, null)
                created.setKeyEntry("import", key, password.toCharArray(), arrayOf(cert))
                target.outputStream().use { out ->
                    created.store(out, password.toCharArray())
                }
                onStep(90, context.getString(R.string.sig_step_keystore_generated))
                algorithm = cert.publicKey.algorithm
            } else {
                throw IllegalArgumentException(context.getString(R.string.sig_error_missing_file))
            }
            val profile = Profile(
                id = id,
                name = name,
                kind = Kind.CUSTOM,
                customFile = target.absolutePath,
                password = password,
                algorithm = algorithm,
            )
            save(profile)
            onStep(100, context.getString(R.string.sig_step_saved))
            return profile
        } catch (e: Exception) {
            target.delete()
            throw e
        }
    }

    private fun verifyKeyCertMatch(key: java.security.PrivateKey, cert: java.security.cert.X509Certificate) {
        val mismatch = runCatching {
            val sig = java.security.Signature.getInstance(
                when (cert.publicKey.algorithm) {
                    "EC" -> "SHA256withECDSA"
                    else -> "SHA256withRSA"
                },
            )
            val sample = ByteArray(64)
            sig.initSign(key)
            sig.update(sample)
            val signed = sig.sign()
            sig.initVerify(cert)
            sig.update(sample)
            !sig.verify(signed)
        }.getOrDefault(true)
        if (mismatch) {
            throw IllegalArgumentException(context.getString(R.string.sig_error_key_cert_mismatch))
        }
    }

    private fun parsePrivateKey(sanitized: ByteArray, algorithm: String, password: String): java.security.PrivateKey {
        val plain = runCatching {
            java.security.KeyFactory.getInstance(algorithm)
                .generatePrivate(java.security.spec.PKCS8EncodedKeySpec(sanitized))
        }.getOrNull()
        if (plain != null) return plain
        val encrypted = runCatching { javax.crypto.EncryptedPrivateKeyInfo(sanitized) }.getOrNull()
        if (encrypted != null) {
            val secret = runCatching {
                javax.crypto.SecretKeyFactory.getInstance(encrypted.algName)
                    .generateSecret(javax.crypto.spec.PBEKeySpec(password.toCharArray()))
            }.getOrNull()
            if (secret != null) {
                val decrypted = runCatching {
                    java.security.KeyFactory.getInstance(algorithm).generatePrivate(encrypted.getKeySpec(secret))
                }.getOrNull()
                if (decrypted != null) return decrypted
            }
        }
        throw IllegalArgumentException(context.getString(R.string.sig_error_private_key_parse_failed))
    }

    private fun stripPemHeader(data: ByteArray): ByteArray {
        val text = String(data, Charsets.US_ASCII)
        if (!text.contains("-----BEGIN")) {
            return data
        }
        val body = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("-----") && !it.contains(':') }
            .joinToString("")
        return android.util.Base64.decode(body, android.util.Base64.DEFAULT)
    }

    fun deleteCustom(id: String) {
        val list = customProfiles().filterNot { it.id == id }
        persist(list)
        File(context.filesDir, "signatures/$id.bin").delete()
        if (defaultProfileId() == id) setDefaultProfile(BUILTIN_XPATCH)
    }

    private fun save(profile: Profile) {
        val list = customProfiles().filterNot { it.id == profile.id } + profile
        persist(list)
    }

    private fun persist(list: List<Profile>) {
        val array = JSONArray()
        list.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("file", item.customFile ?: "")
                    put("password", item.password)
                    put("algorithm", item.algorithm)
                },
            )
        }
        prefs.edit().putString(KEY_PROFILES, array.toString()).apply()
    }

    companion object {
        fun loadKeyStore(file: File, password: String): java.security.KeyStore? {
            val types = listOf("PKCS12", "BKS", "JKS")
            for (type in types) {
                val loaded = runCatching {
                    val store = java.security.KeyStore.getInstance(type)
                    file.inputStream().use { store.load(it, password.toCharArray()) }
                    store
                }.getOrNull()
                if (loaded != null) return loaded
            }
            for (type in types) {
                val loaded = runCatching {
                    val store = java.security.KeyStore.getInstance(type, "BC")
                    file.inputStream().use { store.load(it, password.toCharArray()) }
                    store
                }.getOrNull()
                if (loaded != null) return loaded
            }
            return null
        }

        private const val KEY_PROFILES = "profiles"
        private const val KEY_DEFAULT = "default"
        private const val BIN_SUFFIX = ".bin"

        const val BUILTIN_XPATCH = "xpatch"
        private const val CERT_ASSET = "xp/cert.der"
        private const val KEY_ASSET = "xp/key.pk8"
    }
}
