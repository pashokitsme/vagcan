package dev.vagcan.dash.data

import dev.vagcan.dash.core.MobileCoreBridge
import dev.vagcan.dash.core.ProfileHandle
import dev.vagcan.dash.core.ProfileSummaryData
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Cached profile metadata persisted inside `filesDir/profiles/index.json`.
 */
@Serializable
data class StoredProfileMeta(
    val vin: String,
    val exportedAt: String,
    val sourceKind: String,
    val project: String? = null,
    val language: String,
    val faultLanguage: String? = null,
    val sha256: String,
    val unitCount: Int,
    val channelCount: Int,
    val dtcCount: Int,
    val hasDashPlan: Boolean,
    val importedAtEpochMs: Long,
)

@Serializable
data class ProfileIndex(
    val version: Int = 1,
    val activeVin: String? = null,
    val profiles: List<StoredProfileMeta> = emptyList(),
)

/**
 * Active verified profile entry paired with its open Rust [ProfileHandle].
 */
data class LoadedProfileEntry(
    val meta: StoredProfileMeta,
    val handle: ProfileHandle,
)

/**
 * Offline `.vagprofile` repository storing Rust-verified bundles atomically under
 * `filesDir/profiles/<VIN>.vagprofile` alongside `index.json`.
 */
class ProfileRepository(
    private val profilesDir: File,
    private val mobileCore: MobileCoreBridge,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private var cachedEntry: LoadedProfileEntry? = null

    fun importBundle(
        gzipBytes: ByteArray,
        expectedSha256: String? = null,
    ): Result<LoadedProfileEntry> {
        val handle = mobileCore.loadProfile(gzipBytes, expectedSha256)
            .getOrElse { return Result.failure(it) }

        val summary = handle.summary()
        val vin = validateVin(summary.vin).getOrElse { err ->
            handle.close()
            return Result.failure(err)
        }

        val meta = summary.toStoredMeta(clockMs())
        return synchronized(lock) {
            try {
                writeAtomically(profileFile(vin), gzipBytes)
                val current = readIndexLocked()
                val updatedProfiles = current.profiles
                    .filterNot { it.vin == vin }
                    .plus(meta)
                    .sortedByDescending { it.importedAtEpochMs }
                writeIndexLocked(
                    ProfileIndex(
                        version = INDEX_VERSION,
                        activeVin = vin,
                        profiles = updatedProfiles,
                    ),
                )
                val entry = LoadedProfileEntry(meta = meta, handle = handle)
                swapCachedEntryLocked(entry)
                Result.success(entry)
            } catch (e: Exception) {
                handle.close()
                Result.failure(e)
            }
        }
    }

    fun listProfiles(): List<StoredProfileMeta> = synchronized(lock) {
        readIndexLocked().profiles
    }

    fun activeVin(): String? = synchronized(lock) {
        readIndexLocked().activeVin
    }

    fun loadActive(): Result<LoadedProfileEntry?> = synchronized(lock) {
        val index = readIndexLocked()
        val vin = index.activeVin ?: return@synchronized Result.success(null)
        cachedEntry?.takeIf { it.meta.vin == vin }?.let { return@synchronized Result.success(it) }

        val meta = index.profiles.firstOrNull { it.vin == vin }
            ?: return@synchronized Result.success(null)
        loadStoredProfileLocked(vin, meta).map { entry ->
            swapCachedEntryLocked(entry)
            entry
        }
    }

    fun selectActive(vin: String): Result<LoadedProfileEntry> {
        val safeVin = validateVin(vin).getOrElse { return Result.failure(it) }
        return synchronized(lock) {
            val index = readIndexLocked()
            val meta = index.profiles.firstOrNull { it.vin == safeVin }
                ?: return@synchronized Result.failure(IllegalArgumentException("Profile not found for VIN $safeVin"))

            val entry = if (cachedEntry?.meta?.vin == safeVin) {
                cachedEntry!!
            } else {
                loadStoredProfileLocked(safeVin, meta).getOrElse { return@synchronized Result.failure(it) }
            }

            try {
                writeIndexLocked(index.copy(activeVin = safeVin))
                swapCachedEntryLocked(entry)
                Result.success(entry)
            } catch (e: Exception) {
                if (cachedEntry !== entry) {
                    entry.handle.close()
                }
                Result.failure(e)
            }
        }
    }

    fun deleteProfile(vin: String): Result<Boolean> {
        val safeVin = validateVin(vin).getOrElse { return Result.failure(it) }
        return synchronized(lock) {
            val index = readIndexLocked()
            val existed = index.profiles.any { it.vin == safeVin }
            val file = profileFile(safeVin)
            if (file.exists() && !file.delete()) {
                return@synchronized Result.failure(IOException("Failed to delete stored profile for VIN $safeVin"))
            }

            val remaining = index.profiles.filterNot { it.vin == safeVin }
            val nextActive = when {
                index.activeVin != safeVin -> index.activeVin
                else -> remaining.firstOrNull()?.vin
            }

            if (cachedEntry?.meta?.vin == safeVin) {
                swapCachedEntryLocked(null)
            }

            try {
                writeIndexLocked(
                    index.copy(
                        activeVin = nextActive,
                        profiles = remaining,
                    ),
                )
                Result.success(existed)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    fun closeActiveHandle() = synchronized(lock) {
        swapCachedEntryLocked(null)
    }

    private fun loadStoredProfileLocked(
        vin: String,
        meta: StoredProfileMeta,
    ): Result<LoadedProfileEntry> {
        val file = profileFile(vin)
        if (!file.isFile) {
            return Result.failure(IOException("Stored profile file is missing for VIN $vin"))
        }
        val bytes = try {
            file.readBytes()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val handle = mobileCore.loadProfile(bytes, expectedSha256 = meta.sha256)
            .getOrElse { return Result.failure(it) }
        return Result.success(LoadedProfileEntry(meta = meta, handle = handle))
    }

    private fun swapCachedEntryLocked(next: LoadedProfileEntry?) {
        val previous = cachedEntry
        cachedEntry = next
        if (previous != null && previous.handle !== next?.handle) {
            previous.handle.close()
        }
    }

    private fun profileFile(vin: String): File = File(profilesDir, "$vin$PROFILE_EXTENSION")

    private fun indexFile(): File = File(profilesDir, INDEX_FILENAME)

    private fun readIndexLocked(): ProfileIndex {
        val file = indexFile()
        if (!file.isFile) return ProfileIndex()
        return try {
            json.decodeFromString(ProfileIndex.serializer(), file.readText())
        } catch (_: Exception) {
            ProfileIndex()
        }
    }

    private fun writeIndexLocked(index: ProfileIndex) {
        val payload = json.encodeToString(ProfileIndex.serializer(), index).toByteArray(Charsets.UTF_8)
        writeAtomically(indexFile(), payload)
    }

    private fun ProfileSummaryData.toStoredMeta(importedAtEpochMs: Long): StoredProfileMeta =
        StoredProfileMeta(
            vin = vin,
            exportedAt = exportedAt,
            sourceKind = sourceKind,
            project = project,
            language = language,
            faultLanguage = faultLanguage,
            sha256 = sha256,
            unitCount = unitCount,
            channelCount = channelCount,
            dtcCount = dtcCount,
            hasDashPlan = hasDashPlan,
            importedAtEpochMs = importedAtEpochMs,
        )

    companion object {
        private const val INDEX_VERSION = 1
        private const val INDEX_FILENAME = "index.json"
        private const val PROFILE_EXTENSION = ".vagprofile"
        private val VIN_REGEX = Regex("^[A-Za-z0-9_-]{1,32}$")

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }

        fun validateVin(vin: String): Result<String> {
            val trimmed = vin.trim()
            if (trimmed.isEmpty() || !VIN_REGEX.matches(trimmed) || trimmed.contains("..")) {
                return Result.failure(IllegalArgumentException("Invalid VIN identifier"))
            }
            return Result.success(trimmed)
        }

        internal fun writeAtomically(target: File, content: ByteArray) {
            val parent = target.parentFile
                ?: throw IOException("Target file has no parent directory")
            if (!parent.exists() && !parent.mkdirs()) {
                throw IOException("Failed to create storage directory ${parent.name}")
            }
            val tmp = File(parent, "${target.name}.${System.nanoTime()}.tmp")
            try {
                FileOutputStream(tmp).use { fos ->
                    fos.write(content)
                    fos.flush()
                    fos.fd.sync()
                }
                try {
                    Files.move(
                        tmp.toPath(),
                        target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE,
                    )
                } catch (_: Exception) {
                    Files.move(
                        tmp.toPath(),
                        target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                }
            } catch (e: Exception) {
                tmp.delete()
                throw e
            }
        }
    }
}
