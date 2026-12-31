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
     * Migrates any legacy project containing `sdkconfig` (which overrides `sdkconfig.defaults` in ESP-IDF)
     * by converting its entries to Kconfig choice bools in `sdkconfig.defaults` and deleting `sdkconfig`.
     * Returns the number of migrated projects.
     */
    suspend fun migrateLegacySdkConfigIfNeeded(): Int {
        var migratedCount = 0
        val allProjects = dao.getAllProjects()
        allProjects.forEach { project ->
            val files = dao.getFilesForProject(project.id)
            val legacy = files.firstOrNull { it.relativePath == "sdkconfig" } ?: return@forEach
            val defaults = files.firstOrNull { it.relativePath == "sdkconfig.defaults" }
            if (defaults == null) {
                val migrated = SdkConfigParser.migrateLegacySdkConfig(legacy.content)
                saveFileByPath(project.id, "sdkconfig.defaults", migrated)
                val parsedFlashMb = SdkConfigParser.readFlashSizeMb(migrated)
                if (parsedFlashMb != null && parsedFlashMb != project.flashSizeMb) {
                    updateProject(project.copy(flashSizeMb = parsedFlashMb))
                }
            }
            dao.deleteFileById(legacy.id)
            dao.touchProject(project.id)
            migratedCount++
        }
        return migratedCount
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
        return dao.createProjectWithFiles(entity, imported.files)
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

    suspend fun deleteFile(fileId: Long, projectId: Long) {
        dao.deleteFileById(fileId)
        dao.touchProject(projectId)
    }
}
