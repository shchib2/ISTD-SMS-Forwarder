package com.istd.smsforwarder.data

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
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "sms_messages",
    indices = [
        Index(value = ["dedupKey"], unique = true),
        Index(value = ["receivedAt"])
    ]
)
data class SmsMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Sender exactly as delivered by the network. */
    val sender: String,
    /** Full original text, never modified. */
    val body: String,
    /** Timestamp from the SMS centre. */
    val sentAt: Long,
    /** Time the phone received it. */
    val receivedAt: Long,
    val dedupKey: String,
    /** When the user last opened the share sheet for this message (null = never). */
    val sharedAt: Long? = null
)

@Dao
abstract class SmsDao {

    /** Returns -1 when the message already exists (duplicate). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insert(entity: SmsMessageEntity): Long

    @Query(
        """DELETE FROM sms_messages WHERE id NOT IN (
               SELECT id FROM sms_messages ORDER BY receivedAt DESC, id DESC LIMIT :keep)"""
    )
    abstract suspend fun trimTo(keep: Int)

    /** Inserts then keeps only the newest [keep] rows — atomically. */
    @Transaction
    open suspend fun insertAndTrim(entity: SmsMessageEntity, keep: Int): Long {
        val id = insert(entity)
        if (id > 0) trimTo(keep)
        return id
    }

    @Query("SELECT * FROM sms_messages ORDER BY receivedAt DESC, id DESC LIMIT :limit")
    abstract fun observeLatest(limit: Int): Flow<List<SmsMessageEntity>>

    @Query("SELECT * FROM sms_messages ORDER BY receivedAt DESC, id DESC LIMIT 1")
    abstract fun observeNewest(): Flow<SmsMessageEntity?>

    @Query("SELECT COUNT(*) FROM sms_messages")
    abstract fun observeCount(): Flow<Int>

    @Query("SELECT * FROM sms_messages WHERE id = :id")
    abstract suspend fun getById(id: Long): SmsMessageEntity?

    @Query("UPDATE sms_messages SET sharedAt = :time WHERE id = :id")
    abstract suspend fun markShared(id: Long, time: Long)
}

@Database(entities = [SmsMessageEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun smsDao(): SmsDao

    companion object {
        const val MAX_MESSAGES = 100

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "istd_sms.db"
                ).build().also { instance = it }
            }
    }
}
