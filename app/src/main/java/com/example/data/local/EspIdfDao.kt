package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface EspIdfDao {
    @Query("SELECT * FROM esp_projects ORDER BY updatedAt DESC")
    fun observeProjects(): Flow<List<EspProjectEntity>>

    @Query("SELECT * FROM esp_projects WHERE id = :projectId LIMIT 1")
    fun observeProject(projectId: Long): Flow<EspProjectEntity?>

    @Query("SELECT * FROM esp_projects ORDER BY updatedAt DESC")
    suspend fun getAllProjects(): List<EspProjectEntity>

    @Query("SELECT COUNT(*) FROM esp_projects")
    suspend fun getProjectCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProject(project: EspProjectEntity): Long

    @Update
    suspend fun updateProject(project: EspProjectEntity)

    @Query("UPDATE esp_projects SET updatedAt = :timestamp WHERE id = :projectId")
    suspend fun touchProject(projectId: Long, timestamp: Long = System.currentTimeMillis())

    @Query("DELETE FROM esp_projects WHERE id = :projectId")
    suspend fun deleteProjectById(projectId: Long)

    @Query("SELECT * FROM project_files WHERE projectId = :projectId ORDER BY relativePath ASC")
    fun observeFilesForProject(projectId: Long): Flow<List<ProjectFileEntity>>

    @Query("SELECT * FROM project_files ORDER BY projectId ASC, relativePath ASC")
    fun observeAllFiles(): Flow<List<ProjectFileEntity>>

    @Query("SELECT * FROM project_files WHERE projectId = :projectId ORDER BY relativePath ASC")
    suspend fun getFilesForProject(projectId: Long): List<ProjectFileEntity>

    @Query("SELECT * FROM project_files WHERE projectId = :projectId AND relativePath = :path LIMIT 1")
    suspend fun getFileByPath(projectId: Long, path: String): ProjectFileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFile(file: ProjectFileEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFiles(files: List<ProjectFileEntity>)

    @Query("DELETE FROM project_files WHERE id = :fileId")
    suspend fun deleteFileById(fileId: Long)

    @Transaction
    suspend fun createProjectWithFiles(
        project: EspProjectEntity,
        files: Map<String, String>
    ): Long {
        val now = System.currentTimeMillis()
        val projectId = insertProject(project.copy(updatedAt = now))
        val entities = files.entries.map { (path, content) ->
            ProjectFileEntity(
                projectId = projectId,
                relativePath = path,
                content = content,
                updatedAt = now
            )
        }
        insertFiles(entities)
        return projectId
    }
}
