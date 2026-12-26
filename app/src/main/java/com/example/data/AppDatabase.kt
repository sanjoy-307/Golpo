package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sourceMode: String,
    val sceneCount: Int,
    val totalDurationSec: Float,
    val payloadJson: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "saved_characters")
data class SavedCharacterEntity(
    @PrimaryKey val id: String,
    val name: String,
    val species: String,
    val payloadJson: String,
    val updatedAt: Long
)

/**
 * Durable persistent project version history table (distinct from in-memory Undo/Redo).
 * Survives app restarts and supports safe recovery to prior snapshots.
 */
@Entity(
    tableName = "project_versions",
    indices = [Index(value = ["projectId"])]
)
data class ProjectVersionEntity(
    @PrimaryKey val versionId: String,
    val projectId: String,
    val previousVersionId: String?,
    val operation: String,
    val timestamp: Long,
    val payloadJson: String
)

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ProjectEntity)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface SavedCharacterDao {
    @Query("SELECT * FROM saved_characters ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<SavedCharacterEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SavedCharacterEntity)

    @Query("DELETE FROM saved_characters WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ProjectVersionDao {
    @Query("SELECT * FROM project_versions WHERE projectId = :projectId ORDER BY timestamp DESC, versionId DESC")
    fun observeByProject(projectId: String): Flow<List<ProjectVersionEntity>>

    @Query("SELECT * FROM project_versions WHERE projectId = :projectId ORDER BY timestamp DESC, versionId DESC")
    suspend fun getByProject(projectId: String): List<ProjectVersionEntity>

    @Query("SELECT * FROM project_versions WHERE projectId = :projectId ORDER BY timestamp DESC, versionId DESC LIMIT 1")
    suspend fun getLatestForProject(projectId: String): ProjectVersionEntity?

    @Query("SELECT * FROM project_versions WHERE versionId = :versionId LIMIT 1")
    suspend fun getById(versionId: String): ProjectVersionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ProjectVersionEntity)

    @Query(
        """
        DELETE FROM project_versions
        WHERE projectId = :projectId
          AND versionId NOT IN (
              SELECT versionId FROM project_versions
              WHERE projectId = :projectId
              ORDER BY timestamp DESC, versionId DESC
              LIMIT :keepCount
          )
        """
    )
    suspend fun pruneOldVersions(projectId: String, keepCount: Int)

    @Query("DELETE FROM project_versions WHERE projectId = :projectId")
    suspend fun deleteByProject(projectId: String)
}

@Database(
    entities = [ProjectEntity::class, SavedCharacterEntity::class, ProjectVersionEntity::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun savedCharacterDao(): SavedCharacterDao
    abstract fun projectVersionDao(): ProjectVersionDao

    companion object {
        const val DB_NAME = "golpokar_studio.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `project_versions` (
                        `versionId` TEXT NOT NULL,
                        `projectId` TEXT NOT NULL,
                        `previousVersionId` TEXT,
                        `operation` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        PRIMARY KEY(`versionId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_versions_projectId` ON `project_versions` (`projectId`)"
                )
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
