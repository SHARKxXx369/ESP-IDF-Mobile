package com.example.data

import com.example.data.local.EspIdfDao
import com.example.data.local.EspProjectEntity
import com.example.data.local.ProjectFileEntity
import com.example.domain.EspTarget
import com.example.domain.ImportedZipProject
import com.example.domain.ProjectTemplateType
import com.example.domain.ProjectTemplates
import kotlinx.coroutines.flow.Flow

class ProjectRepository(private val dao: EspIdfDao) {
    val projects: Flow<List<EspProjectEntity>> = dao.observeProjects()
    val allFiles: Flow<List<ProjectFileEntity>> = dao.observeAllFiles()

    fun observeFiles(projectId: Long): Flow<List<ProjectFileEntity>> =
        dao.observeFilesForProject(projectId)

    suspend fun ensureInitialStarterProject() {
        if (dao.getProjectCount() > 0) return
        createProject(
            name = "esp32s3_blink",
            target = EspTarget.ESP32_S3,
            template = ProjectTemplateType.BLINK,
            description = "Starter ESP-IDF v5.3 project with FreeRTOS GPIO blink, sdkconfig, and 8MB OTA partition table."
        )
    }

    suspend fun createProject(
        name: String,
        target: EspTarget,
        template: ProjectTemplateType,
        description: String = template.subtitle
    ): Long {
        val safeName = ProjectTemplates.sanitizeProjectName(name)
        val files = ProjectTemplates.generateFiles(safeName, target, template)
        val entity = EspProjectEntity(
            name = safeName,
            targetId = target.id,
            templateName = template.title,
            description = description,
            flashSizeMb = target.defaultFlashMb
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
