package io.xpatch.patch

import android.content.Context
import com.android.apksig.DefaultApkSignerEngine
import com.android.apksig.util.DataSources
import com.android.apksig.util.RunnablesExecutor
import io.xpatch.R
import io.xpatch.data.SignatureStore
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Security
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec

class ApkSigner(private val context: Context) {

    private val signatureStore = SignatureStore(context)

    fun sign(input: File, output: File, profile: SignatureStore.Profile) {
        val layout = ApkZipStructure.read(context, input)
        val (key, certificate) = load(profile)

        @Suppress("DEPRECATION")
        val signerConfig = DefaultApkSignerEngine.SignerConfig.Builder(
            profile.name,
            key,
            listOf(certificate),
        ).build()
        val engine = DefaultApkSignerEngine.Builder(listOf(signerConfig), MIN_SDK)
            .setV1SigningEnabled(false)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .build()
        engine.setExecutor(RunnablesExecutor.SINGLE_THREADED)

        RandomAccessFile(input, "r").use { source ->
            for (name in layout.entryNames) engine.inputJarEntry(name)
            val contents = DataSources.asDataSource(source, 0, layout.centralDirectoryOffset)
            val centralDirectory = DataSources.asDataSource(
                source,
                layout.centralDirectoryOffset,
                layout.centralDirectorySize,
            )
            val eocd = DataSources.asDataSource(source, layout.eocdOffset, layout.eocdSize.toLong())
            val request = engine.outputZipSections2(contents, centralDirectory, eocd)
            val padding = request.paddingSizeBeforeApkSigningBlock
            val block = request.apkSigningBlock
            request.done()

            val eocdBytes = ByteArray(layout.eocdSize)
            val centralOffset = layout.centralDirectoryOffset + padding + block.size
            source.seek(layout.eocdOffset)
            source.readFully(eocdBytes)
            putU32(eocdBytes, 16, centralOffset)

            FileOutputStream(output, false).buffered(BUFFER_SIZE).use { out ->
                source.seek(0)
                copyRange(source, layout.centralDirectoryOffset, out)
                if (padding > 0) out.write(ByteArray(padding))
                out.write(block)
                source.seek(layout.centralDirectoryOffset)
                copyRange(source, layout.centralDirectorySize, out)
                out.write(eocdBytes)
            }
        }
        engine.outputDone()

        val growth = output.length() - input.length()
        require(growth in 0..MAX_SIGNATURE_OVERHEAD) {
            context.getString(R.string.signer_error_growth, growth)
        }
    }

    private fun copyRange(source: RandomAccessFile, length: Long, out: java.io.OutputStream): Long {
        val buffer = ByteArray(BUFFER_SIZE)
        var left = length
        var copied = 0L
        while (left > 0) {
            val read = source.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
            if (read < 0) break
            out.write(buffer, 0, read)
            left -= read
            copied += read
        }
        return copied
    }

    private fun putU32(data: ByteArray, offset: Int, value: Long) {
        data[offset] = (value and 0xFF).toByte()
        data[offset + 1] = ((value shr 8) and 0xFF).toByte()
        data[offset + 2] = ((value shr 16) and 0xFF).toByte()
        data[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    private fun load(profile: SignatureStore.Profile): Pair<PrivateKey, X509Certificate> {
        return when (profile.kind) {
            SignatureStore.Kind.BUILTIN -> {
                val key = KeyFactory.getInstance(profile.algorithm)
                    .generatePrivate(PKCS8EncodedKeySpec(signatureStore.keyBytes(profile)))
                val cert = CertificateFactory.getInstance("X.509")
                    .generateCertificate(signatureStore.certBytes(profile).inputStream()) as X509Certificate
                key to cert
            }

            SignatureStore.Kind.CUSTOM -> {
                val file = profile.customFile?.let { File(it) }
                    ?: error(context.getString(R.string.signer_error_missing_key_file))

                val keyStore = SignatureStore.loadKeyStore(file, profile.password)
                    ?: error(context.getString(R.string.signer_error_keystore_unreadable))

                val alias = keyStore.aliases().toList().firstOrNull()
                    ?: error(context.getString(R.string.signer_error_keystore_empty))

                val key = keyStore.getKey(alias, profile.password.toCharArray()) as PrivateKey
                val cert = keyStore.getCertificate(alias) as X509Certificate
                key to cert
            }
        }
    }

    private companion object {
        const val MIN_SDK = 26
        const val MAX_SIGNATURE_OVERHEAD = 256L * 1024L
        const val BUFFER_SIZE = 256 * 1024
    }
}
