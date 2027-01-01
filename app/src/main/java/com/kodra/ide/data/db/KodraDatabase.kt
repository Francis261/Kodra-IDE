package com.kodra.ide.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "kodra_projects")
data class KodraProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val packageName: String,
    val rootPath: String,
    val templateId: String,
    val description: String = "",
    val iconColorHex: String = "#22D3EE",
    val kodraVersion: String = "1.0",
    val lastModified: Long = System.currentTimeMillis(),
    val lastBuildStatus: String = "NEVER", // NEVER, READY, SUCCESS, WARNING, FAILED
    val lastBuildTimestamp: Long? = null,
    val isPinned: Boolean = false
)

@Entity(tableName = "build_history")
data class BuildHistoryEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val projectName: String,
    val buildType: String, // DEBUG, RELEASE
    val status: String,    // SUCCESS, FAILED, CANCELLED
    val providerName: String,
    val startedAt: Long,
    val durationMs: Long,
    val errorCount: Int,
    val warningCount: Int,
    val outputPath: String?,
    val outputSha256: String?,
    val logText: String,
    val summaryText: String
)

@Entity(tableName = "recent_files", primaryKeys = ["projectId", "relativePath"])
data class RecentFileEntity(
    val projectId: String,
    val relativePath: String,
    val lastOpenedAt: Long
)

@Dao
interface KodraProjectDao {
    @Query("SELECT * FROM kodra_projects ORDER BY isPinned DESC, lastModified DESC")
    fun observeAll(): Flow<List<KodraProjectEntity>>

    @Query("SELECT * FROM kodra_projects WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): KodraProjectEntity?

    @Query("SELECT COUNT(*) FROM kodra_projects")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(project: KodraProjectEntity)

    @Query("DELETE FROM kodra_projects WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE kodra_projects SET lastModified = :timestamp WHERE id = :id")
    suspend fun touchModified(id: String, timestamp: Long)

    @Query("UPDATE kodra_projects SET lastBuildStatus = :status, lastBuildTimestamp = :timestamp WHERE id = :id")
    suspend fun updateBuildStatus(id: String, status: String, timestamp: Long)

    @Query("UPDATE kodra_projects SET isPinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: String, pinned: Boolean)
}

@Dao
interface BuildHistoryDao {
    @Query("SELECT * FROM build_history ORDER BY startedAt DESC LIMIT 50")
    fun observeAll(): Flow<List<BuildHistoryEntity>>

    @Query("SELECT * FROM build_history WHERE projectId = :projectId ORDER BY startedAt DESC LIMIT 30")
    fun observeForProject(projectId: String): Flow<List<BuildHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: BuildHistoryEntity)

    @Query("DELETE FROM build_history WHERE projectId = :projectId")
    suspend fun deleteForProject(projectId: String)

    @Query("DELETE FROM build_history")
    suspend fun clearAll()
}

@Dao
interface RecentFileDao {
    @Query("SELECT * FROM recent_files WHERE projectId = :projectId ORDER BY lastOpenedAt DESC LIMIT 12")
    fun observeForProject(projectId: String): Flow<List<RecentFileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: RecentFileEntity)

    @Query("DELETE FROM recent_files WHERE projectId = :projectId")
    suspend fun deleteForProject(projectId: String)
}

@Database(
    entities = [KodraProjectEntity::class, BuildHistoryEntity::class, RecentFileEntity::class],
    version = 1,
    exportSchema = false
)
abstract class KodraDatabase : RoomDatabase() {
    abstract fun projectDao(): KodraProjectDao
    abstract fun buildHistoryDao(): BuildHistoryDao
    abstract fun recentFileDao(): RecentFileDao

    companion object {
        @Volatile
        private var INSTANCE: KodraDatabase? = null

        fun getInstance(context: Context): KodraDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    KodraDatabase::class.java,
                    "kodra_ide.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}

class KodraRepository(private val db: KodraDatabase) {
    val allProjects: Flow<List<KodraProjectEntity>> = db.projectDao().observeAll()
    val allBuilds: Flow<List<BuildHistoryEntity>> = db.buildHistoryDao().observeAll()

    fun buildsForProject(projectId: String): Flow<List<BuildHistoryEntity>> =
        db.buildHistoryDao().observeForProject(projectId)

    fun recentFilesForProject(projectId: String): Flow<List<RecentFileEntity>> =
        db.recentFileDao().observeForProject(projectId)

    suspend fun getProject(id: String): KodraProjectEntity? = db.projectDao().getById(id)
    suspend fun projectCount(): Int = db.projectDao().count()
    suspend fun upsertProject(project: KodraProjectEntity) = db.projectDao().upsert(project)
    suspend fun deleteProject(id: String) {
        db.recentFileDao().deleteForProject(id)
        db.buildHistoryDao().deleteForProject(id)
        db.projectDao().deleteById(id)
    }
    suspend fun touchProject(id: String) = db.projectDao().touchModified(id, System.currentTimeMillis())
    suspend fun updateBuildStatus(id: String, status: String) =
        db.projectDao().updateBuildStatus(id, status, System.currentTimeMillis())
    suspend fun togglePin(id: String, pinned: Boolean) = db.projectDao().setPinned(id, pinned)
    suspend fun recordBuild(entry: BuildHistoryEntity) = db.buildHistoryDao().insert(entry)
    suspend fun clearBuilds() = db.buildHistoryDao().clearAll()
    suspend fun recordOpenedFile(projectId: String, path: String) =
        db.recentFileDao().upsert(RecentFileEntity(projectId, path, System.currentTimeMillis()))
}
