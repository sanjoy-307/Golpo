package com.example.data

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.domain.CartoonProject
import com.example.domain.CharacterProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class StudioRepository(
    private val context: Context,
    private val database: AppDatabase = AppDatabase.getInstance(context)
) {
    private val projectDao = database.projectDao()
    private val characterDao = database.savedCharacterDao()
    private val versionDao = database.projectVersionDao()

    internal fun isDatabaseOpen(): Boolean = database.isOpen

    private val _corruptedProjectCount = MutableStateFlow(0)
    val corruptedProjectCount: StateFlow<Int> = _corruptedProjectCount.asStateFlow()

    private val _corruptedCharacterCount = MutableStateFlow(0)
    val corruptedCharacterCount: StateFlow<Int> = _corruptedCharacterCount.asStateFlow()

    val projectsFlow: Flow<List<CartoonProject>> = projectDao.observeAll().map { entities ->
        var corrupt = 0
        val decoded = entities.mapNotNull { entity ->
            val res = ProjectCodec.fromJson(entity.payloadJson)
            if (res.isFailure) {
                corrupt++
                Log.w("StudioRepository", "Corrupted project row id=${entity.id}", res.exceptionOrNull())
            }
            res.getOrNull()
        }
        _corruptedProjectCount.value = corrupt
        decoded
    }

    val savedCharactersFlow: Flow<List<CharacterProfile>> = characterDao.observeAll().map { entities ->
        var corrupt = 0
        val decoded = entities.mapNotNull { entity ->
            val res = ProjectCodec.characterFromJson(entity.payloadJson)
            if (res.isFailure) {
                corrupt++
                Log.w("StudioRepository", "Corrupted character row id=${entity.id}", res.exceptionOrNull())
            }
            res.getOrNull()
        }
        _corruptedCharacterCount.value = corrupt
        decoded
    }

    suspend fun saveProject(project: CartoonProject): CartoonProject = withContext(Dispatchers.IO) {
        val normalized = ProjectCodec.normalize(project.copy(updatedAt = System.currentTimeMillis()))
        val json = ProjectCodec.toJson(normalized)
        projectDao.upsert(
            ProjectEntity(
                id = normalized.id,
                name = normalized.name,
                sourceMode = normalized.sourceMode,
                sceneCount = normalized.scenes.size,
                totalDurationSec = normalized.totalDurationSec,
                payloadJson = json,
                createdAt = normalized.createdAt,
                updatedAt = normalized.updatedAt
            )
        )
        normalized
    }

    suspend fun recordProjectVersion(
        project: CartoonProject,
        operation: String,
        maxVersionsPerProject: Int = 30
    ): ProjectVersionEntity = withContext(Dispatchers.IO) {
        val normalized = ProjectCodec.normalize(project)
        val latest = versionDao.getLatestForProject(normalized.id)
        val now = System.currentTimeMillis()
        val safeTs = if (latest != null && now <= latest.timestamp) latest.timestamp + 1L else now
        val entity = ProjectVersionEntity(
            versionId = "ver_${safeTs}_${UUID.randomUUID().toString().take(8)}",
            projectId = normalized.id,
            previousVersionId = latest?.versionId,
            operation = operation.trim().ifBlank { "সংরক্ষণ" }.take(80),
            timestamp = safeTs,
            payloadJson = ProjectCodec.toJson(normalized)
        )
        versionDao.insert(entity)
        versionDao.pruneOldVersions(normalized.id, maxVersionsPerProject.coerceIn(5, 100))
        entity
    }

    fun observeProjectVersions(projectId: String): Flow<List<ProjectVersionEntity>> =
        versionDao.observeByProject(projectId)

    suspend fun getProjectVersions(projectId: String): List<ProjectVersionEntity> =
        withContext(Dispatchers.IO) { versionDao.getByProject(projectId) }

    suspend fun restoreProjectVersion(versionId: String): Result<CartoonProject> =
        withContext(Dispatchers.IO) {
            runCatching {
                val version = versionDao.getById(versionId)
                    ?: throw IllegalStateException("অনুরোধকৃত ভার্সনটি পাওয়া যায়নি।")
                val restored = ProjectCodec.fromJson(version.payloadJson).getOrThrow()
                val saved = saveProject(restored)
                recordProjectVersion(saved, "পুনরুদ্ধার: ${version.operation.take(40)}")
                saved
            }
        }

    suspend fun loadProject(id: String): CartoonProject? = withContext(Dispatchers.IO) {
        projectDao.getById(id)?.let { ProjectCodec.fromJson(it.payloadJson).getOrNull() }
    }

    suspend fun deleteProject(id: String) = withContext(Dispatchers.IO) {
        projectDao.deleteById(id)
        versionDao.deleteByProject(id)
    }

    suspend fun saveReusableCharacter(character: CharacterProfile) = withContext(Dispatchers.IO) {
        val clean = ProjectCodec.normalizeCharacter(character.copy(isReusable = true))
        characterDao.upsert(
            SavedCharacterEntity(
                id = clean.id,
                name = clean.name,
                species = clean.species,
                payloadJson = ProjectCodec.characterToJson(clean),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteReusableCharacter(id: String) = withContext(Dispatchers.IO) {
        characterDao.deleteById(id)
    }

    fun mediaDir(): File = File(context.filesDir, "media").apply { mkdirs() }
    fun exportsDir(): File = File(context.filesDir, "exports").apply { mkdirs() }

    suspend fun copyUriToMedia(
        uri: Uri,
        prefix: String,
        extension: String,
        maxBytes: Long = 25L * 1024L * 1024L
    ): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safePrefix = prefix.replace(Regex("[^a-zA-Z0-9_]"), "").ifBlank { "media" }.take(20)
                val safeExt = extension.trim().lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "bin" }.take(8)
                val baseDir = mediaDir().canonicalFile
                val target = File(baseDir, "${safePrefix}_${UUID.randomUUID().toString().take(8)}.$safeExt").canonicalFile
                if (!target.path.startsWith(baseDir.path + File.separator)) {
                    throw SecurityException("অবৈধ মিডিয়া পাথ।")
                }
                val limit = maxBytes.coerceAtLeast(1024L)
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        target.outputStream().use { output ->
                            val buf = ByteArray(8192)
                            var total = 0L
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                total += read
                                if (total > limit) {
                                    throw IllegalArgumentException("ফাইলটি খুব বড় (সর্বোচ্চ ${limit / (1024L * 1024L)} MB)।")
                                }
                                output.write(buf, 0, read)
                            }
                        }
                    } ?: throw IllegalStateException("ফাইলটি পড়া যায়নি।")
                    if (target.length() <= 0L) {
                        target.delete()
                        throw IllegalStateException("ফাইলটি খালি।")
                    }
                    target
                } catch (e: Exception) {
                    if (target.exists()) target.delete()
                    throw e
                }
            }
        }

    suspend fun writeExportText(fileName: String, content: String): File = withContext(Dispatchers.IO) {
        val baseDir = exportsDir().canonicalFile
        val leafName = fileName.substringAfterLast('/').substringAfterLast('\\')
        val hasDot = leafName.contains('.')
        val baseName = if (hasDot) leafName.substringBeforeLast('.') else leafName
        val ext = if (hasDot) leafName.substringAfterLast('.').ifBlank { "txt" } else "txt"
        val cleanName = ProjectCodec.safeFileName(baseName, ext)
        val file = File(baseDir, cleanName).canonicalFile
        if (!file.path.startsWith(baseDir.path + File.separator)) {
            throw SecurityException("অবৈধ ফাইল পাথ।")
        }
        val tmp = File(baseDir, "$cleanName.tmp")
        try {
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
        file
    }

    /**
     * Read-only integrity scan of local history and exported files.
     * NEVER auto-deletes user projects, videos, or orphan files — only reports status honestly.
     */
    suspend fun scanHistoryIntegrity(projects: List<CartoonProject>): HistoryIntegrityReport =
        withContext(Dispatchers.IO) {
            val statusByProjectId = mutableMapOf<String, HistoryMediaStatus>()
            val referencedPaths = mutableSetOf<String>()
            var validExports = 0
            var missingExports = 0
            var failedExports = 0

            projects.forEach { proj ->
                val videoPath = proj.lastExportedVideoPath.trim()
                val thumbPath = proj.lastThumbnailPath.trim()
                if (thumbPath.isNotEmpty()) {
                    runCatching { referencedPaths += File(thumbPath).canonicalPath }
                }
                when {
                    proj.exportStatus == "failed" -> {
                        statusByProjectId[proj.id] = HistoryMediaStatus.EXPORT_FAILED
                        failedExports++
                    }
                    videoPath.isNotEmpty() -> {
                        val file = File(videoPath)
                        runCatching { referencedPaths += file.canonicalPath }
                        val validFile = ProjectCodec.isAllowedLocalPath(videoPath) &&
                            file.exists() && file.isFile && file.canRead() && file.length() > 0L
                        if (validFile) {
                            statusByProjectId[proj.id] = HistoryMediaStatus.READY
                            validExports++
                        } else {
                            statusByProjectId[proj.id] = HistoryMediaStatus.MISSING_MEDIA
                            missingExports++
                        }
                    }
                    proj.exportStatus == "exported" || proj.exportStatus == "missing_media" -> {
                        statusByProjectId[proj.id] = HistoryMediaStatus.MISSING_MEDIA
                        missingExports++
                    }
                    else -> {
                        statusByProjectId[proj.id] = HistoryMediaStatus.DRAFT
                    }
                }
            }

            val orphanFiles = runCatching {
                val base = exportsDir()
                base.listFiles()
                    ?.filter { it.isFile && it.name.endsWith(".mp4", ignoreCase = true) }
                    ?.filter { it.canonicalPath !in referencedPaths }
                    ?.map { it.name }
                    .orEmpty()
            }.getOrDefault(emptyList())

            HistoryIntegrityReport(
                statusByProjectId = statusByProjectId,
                validExportCount = validExports,
                missingMediaCount = missingExports,
                failedExportCount = failedExports,
                corruptedDbRowCount = _corruptedProjectCount.value,
                orphanExportFiles = orphanFiles,
                scannedAtMs = System.currentTimeMillis()
            )
        }
}

enum class HistoryMediaStatus {
    DRAFT,
    READY,
    MISSING_MEDIA,
    EXPORT_FAILED
}

data class HistoryIntegrityReport(
    val statusByProjectId: Map<String, HistoryMediaStatus> = emptyMap(),
    val validExportCount: Int = 0,
    val missingMediaCount: Int = 0,
    val failedExportCount: Int = 0,
    val corruptedDbRowCount: Int = 0,
    val orphanExportFiles: List<String> = emptyList(),
    val scannedAtMs: Long = 0L
)

