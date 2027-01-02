package com.example.data

import com.example.data.local.EspIdfDao
import com.example.data.local.EspProjectEntity
import com.example.data.local.ProjectFileEntity
import com.example.domain.EspTarget
import com.example.domain.ImportedZipProject
import com.example.domain.ProjectTemplateType
import com.example.domain.ProjectTemplates
import com.example.domain.SdkConfigParser
import kotlinx.coroutines.flow.Flow

class ProjectRepository(private val dao: EspIdfDao) {
    val projects: Flow<List<EspProjectEntity>> = dao.observeProjects()
    val allFiles: Flow<List<ProjectFileEntity>> = dao.observeAllFiles()

    fun observeFiles(projectId: Long): Flow<List<ProjectFileEntity>> =
        dao.observeFilesForProject(projectId)

    suspend fun ensureInitialStarterProject() {
        if (dao.getProjectCount() > 0) return
        val profile = com.example.domain.BoardProfile.defaultFor(EspTarget.ESP32_S3)
        createProject(
            name = "esp32s3_blink",
            target = EspTarget.ESP32_S3,
            template = ProjectTemplateType.BLINK,
            description = "Starter Blink project (${profile.name}) with led_strip, sdkconfig.defaults, and ${profile.defaultFlashMb}MB single-factory partitions.",
            flashSizeMb = profile.defaultFlashMb,
            ledGpio = profile.ledGpio,
            ledType = profile.ledType
        )
    }

    /**
     * Migrates legacy projects:
     * - Converts old derived string keys (e.g. CONFIG_ESPTOOLPY_FLASHSIZE="4MB") in existing `sdkconfig.defaults`.
     * - If `sdkconfig` exists without `sdkconfig.defaults`, migrates its content into `sdkconfig.defaults`.
     * - Renames `sdkconfig` to `sdkconfig.old` instead of deleting it so menuconfig settings are preserved.
     * Returns the number of migrated projects.
     */
    suspend fun migrateLegacySdkConfigIfNeeded(): Int {
        var migratedCount = 0
        dao.getAllProjects().forEach { project ->
            if (migrateProjectSdkConfig(project)) {
                migratedCount++
            }
        }
        return migratedCount
    }

    private suspend fun migrateProjectSdkConfig(project: EspProjectEntity): Boolean {
        val files = dao.getFilesForProject(project.id)
        val legacy = files.firstOrNull { it.relativePath == "sdkconfig" }
        val defaults = files.firstOrNull { it.relativePath == "sdkconfig.defaults" }
        var changed = false
        var updatedProject = project

        if (defaults != null && SdkConfigParser.needsLegacyMigration(defaults.content)) {
            val migratedDefaults = SdkConfigParser.migrateLegacySdkConfig(defaults.content)
            saveFileByPath(project.id, "sdkconfig.defaults", migratedDefaults)
            val parsedFlashMb = SdkConfigParser.readFlashSizeMb(migratedDefaults)
            if (parsedFlashMb != null && parsedFlashMb != updatedProject.flashSizeMb) {
                updatedProject = updatedProject.copy(flashSizeMb = parsedFlashMb)
                updateProject(updatedProject)
            }
            changed = true
        }

        if (legacy != null) {
            if (defaults == null) {
                val migrated = SdkConfigParser.migrateLegacySdkConfig(legacy.content)
                saveFileByPath(project.id, "sdkconfig.defaults", migrated)
                val parsedFlashMb = SdkConfigParser.readFlashSizeMb(migrated)
                if (parsedFlashMb != null && parsedFlashMb != updatedProject.flashSizeMb) {
                    updatedProject = updatedProject.copy(flashSizeMb = parsedFlashMb)
                    updateProject(updatedProject)
                }
            }
            // Rename sdkconfig -> sdkconfig.old so imported menuconfig settings are never lost
            saveFileByPath(project.id, "sdkconfig.old", legacy.content)
            dao.deleteFileById(legacy.id)
            changed = true
        }

        if (changed) {
            dao.touchProject(project.id)
        }
        return changed
    }

    suspend fun createProject(
        name: String,
        target: EspTarget,
        template: ProjectTemplateType,
        description: String = template.subtitle,
        flashSizeMb: Int = target.defaultFlashMb,
        ledGpio: Int = com.example.domain.BoardProfile.defaultFor(target).ledGpio,
        ledType: com.example.domain.LedType = com.example.domain.BoardProfile.defaultFor(target).ledType
    ): Long {
        val safeName = ProjectTemplates.sanitizeProjectName(name)
        val files = ProjectTemplates.generateFiles(
            projectName = safeName,
            target = target,
            template = template,
            flashSizeMb = flashSizeMb,
            ledGpio = ledGpio,
            ledType = ledType
        )
        val entity = EspProjectEntity(
            name = safeName,
            targetId = target.id,
            idfVersion = "",
            templateName = template.title,
            description = description,
            flashSizeMb = flashSizeMb
        )
        return dao.createProjectWithFiles(entity, files)
    }

    suspend fun importProject(imported: ImportedZipProject): Long {
        val entity = EspProjectEntity(
            name = imported.name,
            targetId = imported.target.id,
            templateName = "Imported ZIP",
            description = "Imported from archive (${imported.files.size} files)",
            flashSizeMb = imported.flashSizeMb
        )
        val id = dao.createProjectWithFiles(entity, imported.files)
        migrateProjectSdkConfig(entity.copy(id = id))
        return id
    }

    suspend fun updateProject(project: EspProjectEntity) {
        dao.updateProject(project.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteProject(projectId: Long) {
        dao.deleteProjectById(projectId)
    }

    suspend fun getFiles(projectId: Long): List<ProjectFileEntity> =
        dao.getFilesForProject(projectId)

    suspend fun saveFile(file: ProjectFileEntity, newContent: String) {
        val now = System.currentTimeMillis()
        dao.upsertFile(file.copy(content = newContent, updatedAt = now))
        dao.touchProject(file.projectId, now)
    }

    suspend fun saveFileById(fileId: Long, projectId: Long, relativePath: String, newContent: String) {
        val now = System.currentTimeMillis()
        dao.upsertFile(
            ProjectFileEntity(
                id = fileId,
                projectId = projectId,
                relativePath = relativePath,
                content = newContent,
                updatedAt = now
            )
        )
        dao.touchProject(projectId, now)
    }

    suspend fun saveFileByPath(projectId: Long, relativePath: String, content: String) {
        val existing = dao.getFileByPath(projectId, relativePath)
        val now = System.currentTimeMillis()
        if (existing != null) {
            dao.upsertFile(existing.copy(content = content, updatedAt = now))
        } else {
            dao.upsertFile(
                ProjectFileEntity(
                    projectId = projectId,
                    relativePath = relativePath,
                    content = content,
                    updatedAt = now
                )
            )
        }
        dao.touchProject(projectId, now)
    }

    suspend fun renameFile(fileId: Long, projectId: Long, newPath: String) {
        val file = dao.getFilesForProject(projectId).firstOrNull { it.id == fileId } ?: return
        val now = System.currentTimeMillis()
        dao.upsertFile(file.copy(relativePath = newPath, updatedAt = now))
        dao.touchProject(projectId, now)
    }

    suspend fun deleteFile(fileId: Long, projectId: Long) {
        dao.deleteFileById(fileId)
        dao.touchProject(projectId)
    }
}
