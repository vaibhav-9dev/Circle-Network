package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        UserEntity::class,
        InvitationEntity::class,
        DeviceEntity::class,
        FriendRequestEntity::class,
        PostEntity::class,
        CommentEntity::class,
        StoryEntity::class,
        ConversationEntity::class,
        LocalMessageEntity::class,
        RecoveryMetadataEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class CircleDatabase : RoomDatabase() {
    abstract fun circleDao(): CircleDao

    companion object {
        @Volatile
        private var instance: CircleDatabase? = null

        /**
         * Removes any legacy pre-seeded profile, device, invite, story, post, comment,
         * conversation, or message rows from earlier v1 installations while preserving
         * the real user's account, keys, recovery vault, and authored data.
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM local_messages WHERE messageId IN ('msg_seed_1','msg_seed_2','msg_seed_3') OR conversationId IN ('conv_dm_usr_maya','conv_grp_weekend')")
                db.execSQL("DELETE FROM conversations WHERE conversationId IN ('conv_dm_usr_maya','conv_grp_weekend') OR title IN ('maya.k','Late Night Studio')")
                db.execSQL("DELETE FROM comments WHERE commentId = 'cmt_1' OR postId IN ('pst_1','pst_2')")
                db.execSQL("DELETE FROM posts WHERE postId IN ('pst_1','pst_2') OR authorUserId IN ('usr_maya','usr_kai','usr_elena')")
                db.execSQL("DELETE FROM stories WHERE storyId IN ('sty_1','sty_2') OR authorUserId IN ('usr_maya','usr_kai','usr_elena')")
                db.execSQL("DELETE FROM friend_requests WHERE requestId = 'req_sora' OR fromUserId = 'usr_sora' OR fromUsername = 'sora.t'")
                db.execSQL("DELETE FROM invitations WHERE inviteId = 'inv_welcome'")
                db.execSQL("DELETE FROM devices WHERE deviceId = 'dev_tablet_sec'")
                db.execSQL("DELETE FROM users WHERE (userId IN ('usr_maya','usr_kai','usr_elena','usr_sora') OR username IN ('maya.k','kai.dev','elena.m','sora.t')) AND isCurrentUser = 0")
            }
        }

        fun getInstance(context: Context): CircleDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CircleDatabase::class.java,
                    "circle_encrypted_local.db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
    }
}
