package com.presenterpal.app

import android.content.Context
import android.util.AtomicFile
import com.presenterpal.app.pairing.CredentialStore
import java.io.File

/** App-private JSON file, excluded from Android cloud/transfer backups. */
class AndroidCredentialStore(context: Context) : CredentialStore {
    private val file = AtomicFile(File(context.noBackupFilesDir, "presenter-pal-phone.json"))

    override fun read(): String? {
        return try {
            file.readFully().toString(Charsets.UTF_8)
        } catch (_: Exception) { clear(); null }
    }

    override fun write(value: String): Boolean = try {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val output = file.startWrite()
        try { output.write(bytes); file.finishWrite(output) }
        catch (error: Exception) { file.failWrite(output); throw error }
        true
    } catch (_: Exception) { false }

    override fun clear(): Boolean = try { file.delete(); !file.baseFile.exists() } catch (_: Exception) { false }
}
