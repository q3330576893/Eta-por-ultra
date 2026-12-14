package io.github.mangi.eta.data.db

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import io.github.mangi.eta.core.EtaTrace
import java.io.File

/** 结构版本的唯一来源：@Database 与自检页共用，文案里不再写字面量。 */
internal const val ETA_DB_SCHEMA_VERSION = 40

/** 库版本不兼容时的保留记录：旧库没有被删除，只是改名留在原目录。 */
internal data class DbRecovery(
    val recoveredAt: Long,
    val preservedFiles: List<String>,
    val reason: String,
)

@Database(
    entities = [
        AgentTextChunkEntity::class,
        ConversationEntity::class,
        ConversationCategoryEntity::class,
        ConversationContextCheckpointEntity::class,
        ConversationMessageEntity::class,
        ConversationStateEntity::class,
        ProviderEntity::class,
        ProviderModelEntity::class,
        RuntimeResultEntity::class,
        RuntimeArchiveRunEntity::class,
        RuntimeArchiveEventEntity::class,
        RuntimeInFlightRunEntity::class,
        RuntimeInFlightEventEntity::class,
        SkillRegistryEntity::class,
        SkillFeedbackEntity::class,
        McpServerEntity::class,
        CharacterEntity::class,
        UserPersonaEntity::class,
        AgentTaskEntity::class,
        AgentTaskRunEntity::class,
        TokenUsageRecordEntity::class,
        ProjectEntity::class,
    ],
    version = ETA_DB_SCHEMA_VERSION,
    // schema JSON 进仓库：CI 与人工都能看到每次结构变更，迁移漏注册在 review 阶段就暴露。
    exportSchema = true,
)
internal abstract class EtaDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun providerDao(): ProviderDao
    abstract fun runtimeRunDao(): RuntimeRunDao
    abstract fun skillDao(): SkillDao
    abstract fun mcpServerDao(): McpServerDao
    abstract fun characterDao(): CharacterDao
    abstract fun agentTaskDao(): AgentTaskDao
    abstract fun tokenUsageDao(): TokenUsageDao
    abstract fun tokenUsageLedgerDao(): TokenUsageLedgerDao
    abstract fun projectDao(): ProjectDao

    companion object {
        @Volatile
        private var instance: EtaDatabase? = null

        /** 最近一次“版本不兼容 → 保留旧库并重建”的记录，供自检页与诊断包读取。 */
        @Volatile
        internal var lastRecovery: DbRecovery? = null
            private set

        fun get(context: Context): EtaDatabase =
            instance ?: synchronized(this) {
                instance ?: open(context.applicationContext).also { instance = it }
            }

        private fun open(context: Context): EtaDatabase {
            val database = build(context)
            return try {
                // Room 的迁移/降级检查发生在首次真正打开时；这里主动触发，
                // 版本不兼容才能在这一层被接住，而不是等某个 DAO 查询时随机炸。
                database.openHelper.writableDatabase
                database
            } catch (error: IllegalStateException) {
                // 绝不删库：缺迁移、降级安装、恢复了更高版本的备份，都只把原库改名保留。
                val preserved = runCatching { quarantineDatabaseFiles(context, "eta.db") }
                    .getOrElse { emptyList() }
                lastRecovery = DbRecovery(
                    recoveredAt = System.currentTimeMillis(),
                    preservedFiles = preserved.map(File::getName),
                    reason = error.message.orEmpty().take(200),
                )
                EtaTrace.log(
                    "db.incompatible-quarantined",
                    "数据库版本不兼容，已保留原库并重建（${preserved.size} 个文件）：" +
                        error.message.orEmpty().take(120),
                )
                build(context).also { it.openHelper.writableDatabase }
            }
        }

        private fun build(context: Context): EtaDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                EtaDatabase::class.java,
                "eta.db",
            )
                    .addMigrations(
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13,
                        MIGRATION_13_14,
                        MIGRATION_14_15,
                        MIGRATION_15_16,
                        MIGRATION_16_17,
                        MIGRATION_17_18,
                        MIGRATION_18_19,
                        MIGRATION_19_20,
                        MIGRATION_20_21,
                        MIGRATION_21_22,
                        MIGRATION_22_23,
                        MIGRATION_23_24,
                        MIGRATION_24_25,
                        MIGRATION_25_26,
                        MIGRATION_26_27,
                        MIGRATION_27_28,
                        MIGRATION_28_29,
                        MIGRATION_29_30,
                        MIGRATION_30_31,
                        MIGRATION_31_32,
                        MIGRATION_32_33,
                        MIGRATION_33_34,
                        MIGRATION_34_35,
                        MIGRATION_35_36,
                        MIGRATION_36_37,
                        MIGRATION_37_38,
                        MIGRATION_38_39,
                        MIGRATION_39_40,
                    )
                    .addCallback(object : Callback() {
                        override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) { createTextChunkCleanup(db) }
                        override fun onOpen(db: androidx.sqlite.db.SupportSQLiteDatabase) { createTextChunkCleanup(db) }
                    })
                    // 不设 fallbackToDestructiveMigration：缺迁移/降级/高版本库一律交给 open() 保留旧库后重建，
                    // 绝不静默 DROP 用户数据。
                    .build()

        /**
         * 把不兼容的数据库整体改名保留（含 -wal/-shm/-journal），绝不删除。
         * 返回真正保留下来的文件；改名失败时退化为“复制后删除原文件”，仍不丢数据。
         */
        internal fun quarantineDatabaseFiles(context: Context, baseName: String): List<File> {
            val directory = context.getDatabasePath(baseName).parentFile ?: return emptyList()
            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss-SSS", java.util.Locale.US)
                .format(java.util.Date())
            return listOf(baseName, "$baseName-wal", "$baseName-shm", "$baseName-journal")
                .map { name -> File(directory, name) }
                .filter(File::exists)
                .mapNotNull { source ->
                    val target = File(directory, "${source.name}.broken-$stamp")
                    val renamed = runCatching { source.renameTo(target) && !source.exists() }.getOrDefault(false)
                    if (renamed) return@mapNotNull target
                    val copied = runCatching {
                        source.copyTo(target, overwrite = true)
                        source.delete()
                        target
                    }.getOrNull()
                    copied
                }
        }

        @VisibleForTesting
        internal fun closeForTests() {
            synchronized(this) {
                instance?.close()
                instance = null
            }
        }

        // Versions 22-24 of the vivo branch predate upstream's conversation model binding.
        internal val MIGRATION_24_25 = Migration(24, 25) { database ->
            val hasModelId = database.query("PRAGMA table_info(conversations)").use { cursor ->
                val column = cursor.getColumnIndexOrThrow("name")
                var found = false
                while (cursor.moveToNext()) if (cursor.getString(column) == "model_id") found = true
                found
            }
            if (!hasModelId) database.execSQL("ALTER TABLE conversations ADD COLUMN model_id TEXT")
        }

        /** 26：会话收藏置顶。新列默认 0，旧库升级后全部为非置顶。 */
        internal val MIGRATION_25_26 = Migration(25, 26) { database ->
            database.execSQL("ALTER TABLE conversations ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
        }

        /** 27：会话分类。新增分类表与会话归属列，旧会话全部留在未分类。 */
        internal val MIGRATION_26_27 = Migration(26, 27) { database ->
            database.execSQL("CREATE TABLE IF NOT EXISTS conversation_categories (id TEXT NOT NULL, name TEXT NOT NULL, sort_order INTEGER NOT NULL, created_at INTEGER NOT NULL, PRIMARY KEY(id))")
            database.execSQL("ALTER TABLE conversations ADD COLUMN category_id TEXT")
        }

        /** 28：历史用量统计表。保留顺序升级路径，32 → 33 再移除此表。 */
        internal val MIGRATION_27_28 = Migration(27, 28) { database ->
            database.execSQL("CREATE TABLE IF NOT EXISTS token_usage_records (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, conversation_id TEXT, model_id TEXT, created_at INTEGER NOT NULL, kind TEXT NOT NULL, context_tokens INTEGER, input_tokens INTEGER, output_tokens INTEGER, reasoning_tokens INTEGER, cached_tokens INTEGER, duration_ms INTEGER)")
            database.execSQL("CREATE INDEX IF NOT EXISTS index_token_usage_records_created_at ON token_usage_records (created_at)")
        }

        internal val MIGRATION_23_24 = Migration(23, 24) { database ->
            database.execSQL("ALTER TABLE conversations ADD COLUMN last_model_usage_json TEXT NOT NULL DEFAULT ''")
        }

        internal val MIGRATION_22_23 = Migration(22, 23) { database ->
            createAgentTaskTables(database)
            database.execSQL("ALTER TABLE conversation_messages ADD COLUMN request_duration_ms INTEGER")
        }

        private fun createAgentTaskTables(database: androidx.sqlite.db.SupportSQLiteDatabase) {
            database.execSQL("CREATE TABLE IF NOT EXISTS agent_tasks (" +
                "id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, prompt TEXT NOT NULL, triggerJson TEXT NOT NULL, " +
                "enabled INTEGER NOT NULL, nextRunAt INTEGER, cooldownSeconds INTEGER NOT NULL, maxRuns INTEGER NOT NULL, " +
                "runCount INTEGER NOT NULL, lastStartedAt INTEGER, lastStatus TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
            database.execSQL("CREATE TABLE IF NOT EXISTS agent_task_runs (" +
                "id TEXT NOT NULL PRIMARY KEY, taskId TEXT NOT NULL, fireKey TEXT NOT NULL, status TEXT NOT NULL, " +
                "eventJson TEXT NOT NULL, queuedAt INTEGER NOT NULL, startedAt INTEGER, finishedAt INTEGER, resultPreview TEXT NOT NULL)")
            database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_agent_task_runs_taskId_fireKey ON agent_task_runs(taskId,fireKey)")
        }

        internal val MIGRATION_19_20 = Migration(19, 20) { database ->
            database.execSQL("ALTER TABLE conversation_context_checkpoints ADD COLUMN journal_json TEXT NOT NULL DEFAULT ''")
            database.execSQL("ALTER TABLE runtime_inflight_runs ADD COLUMN transcript_json TEXT NOT NULL DEFAULT '[]'")
            database.execSQL("CREATE TABLE IF NOT EXISTS agent_text_chunks (" +
                "owner_table TEXT NOT NULL, owner_id TEXT NOT NULL, field TEXT NOT NULL, " +
                "chunk_index INTEGER NOT NULL, content TEXT NOT NULL, " +
                "PRIMARY KEY(owner_table, owner_id, field, chunk_index))")
            database.execSQL("UPDATE conversation_context_checkpoints SET journal_json = history_json")
            HistoryPayloadMigration.migrate(database)
            createTextChunkCleanup(database)
        }

        internal val MIGRATION_20_21 = Migration(20, 21) { database ->
            database.execSQL("ALTER TABLE conversations ADD COLUMN roleplay_json TEXT NOT NULL DEFAULT ''")
            database.execSQL("ALTER TABLE conversations ADD COLUMN revisions_json TEXT NOT NULL DEFAULT ''")
            listOf("runtime_results", "runtime_archive_runs", "runtime_inflight_runs").forEach { table ->
                database.execSQL("ALTER TABLE $table ADD COLUMN rewrite_target_message_id TEXT")
            }
            database.execSQL("CREATE TABLE IF NOT EXISTS roleplay_characters (" +
                "id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, card_json TEXT NOT NULL, " +
                "avatar_path TEXT, archived INTEGER NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)")
            database.execSQL("CREATE TABLE IF NOT EXISTS roleplay_user_persona (" +
                "id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, description TEXT NOT NULL)")
            createTextChunkCleanup(database)
        }

        internal val MIGRATION_21_22 = Migration(21, 22) { database ->
            database.execSQL("ALTER TABLE conversations ADD COLUMN model_id TEXT")
        }

        internal val MIGRATION_28_29 = Migration(28, 29) { database ->
            database.execSQL("ALTER TABLE model_providers ADD COLUMN auth_mode TEXT NOT NULL DEFAULT 'api_key'")
        }

        /**
         * 29 → 30：会话分支（分叉来源 / 分叉点 / 整棵树的根）与消息时间戳。
         *
         * - 老消息没有真实时间，`created_at` 留 0，界面按「不显示时间」处理，不回填假时间。
         * - 老会话把 `branch_root_id` 回填成自身 id，这样第一次分叉时整棵树可以直接由
         *   `branch_root_id` 一次查出来，不需要递归。
         */
        internal val MIGRATION_29_30 = Migration(29, 30) { database ->
            database.execSQL("ALTER TABLE conversations ADD COLUMN parent_conversation_id TEXT")
            database.execSQL("ALTER TABLE conversations ADD COLUMN parent_message_id TEXT")
            database.execSQL("ALTER TABLE conversations ADD COLUMN branch_root_id TEXT")
            database.execSQL("UPDATE conversations SET branch_root_id = id WHERE branch_root_id IS NULL")
            database.execSQL(
                "CREATE INDEX IF NOT EXISTS index_conversations_branch_root_id ON conversations(branch_root_id)"
            )
            database.execSQL("ALTER TABLE conversation_messages ADD COLUMN created_at INTEGER NOT NULL DEFAULT 0")
        }

        /**
         * 30 → 31：上下文构成与耗时明细。
         *
         * 五列全部可空，旧消息升级后为 NULL —— 面板按「没有就不画」处理，不回填假数据。
         * 存下来是因为这些值只能从运行期拿到：不落库的话，应用重启后历史消息的用量面板
         * 就只剩头部与进度条。
         */
        internal val MIGRATION_30_31 = Migration(30, 31) { database ->
            database.execSQL("ALTER TABLE conversation_messages ADD COLUMN system_prompt_tokens INTEGER")
            database.execSQL("ALTER TABLE conversation_messages ADD COLUMN tool_definition_tokens INTEGER")
            database.execSQL("ALTER TABLE conversation_messages ADD COLUMN conversation_tokens INTEGER")
            database.execSQL("ALTER TABLE conversation_messages ADD COLUMN first_token_ms INTEGER")
            database.execSQL("ALTER TABLE conversation_messages ADD COLUMN tool_duration_ms INTEGER")
        }

        /**
         * 31 → 32：run 内请求数。
         *
         * 用量面板从「单次响应」改成「整轮任务」：模型用时、输出、缓存命中都是本次 run 的累计，
         * 首 token 显示的是平均值，所以需要知道一共几次请求。
         */
        internal val MIGRATION_31_32 = Migration(31, 32) { database ->
            database.execSQL("ALTER TABLE conversation_messages ADD COLUMN request_count INTEGER")
        }

        /** 33：移除设置中的 Token 用量统计，保留会话、消息和运行期上下文数据。 */
        internal val MIGRATION_32_33 = Migration(32, 33) { database ->
            database.execSQL("DROP TABLE IF EXISTS token_usage_records")
        }

        /**
         * 34：新增本地 Skill 评分反馈表（3.3 评分反馈闭环）。
         *
         * 仅新建 `skill_feedback`，不改动 `skill_registry`，旧技能的启用/来源/安装状态原样保留。
         * `id` 自增主键；`rating` 存 1..5；`comment` 为脱敏限长文本；`created_at` 为写入时间戳。
         * 另建 `skill_id` 索引，供按技能查询与平均分汇总走索引。
         */
        internal val MIGRATION_33_34 = Migration(33, 34) { database ->
            database.execSQL(
                "CREATE TABLE IF NOT EXISTS skill_feedback (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "skill_id TEXT NOT NULL, " +
                    "rating INTEGER NOT NULL, " +
                    "comment TEXT NOT NULL, " +
                    "created_at INTEGER NOT NULL)"
            )
            database.execSQL(
                "CREATE INDEX IF NOT EXISTS index_skill_feedback_skill_id ON skill_feedback(skill_id)"
            )
        }

        /** 35: per-model request hook configuration; existing models default to disabled. */
        internal val MIGRATION_34_35 = Migration(34, 35) { database ->
            database.execSQL("ALTER TABLE provider_models ADD COLUMN request_hook_json TEXT NOT NULL DEFAULT '{}'")
        }

        /**
         * 36: 移除按模型的请求提示词（模型级 Hook）。
         *
         * 该功能与全局「提示词与工具边界」都会写进 system 段，位置重叠、语义重复，
         * 已整体下线；全局设置成为唯一的提示词入口。旧列数据直接丢弃。
         */
        internal val MIGRATION_35_36 = Migration(35, 36) { database ->
            database.execSQL("ALTER TABLE provider_models DROP COLUMN request_hook_json")
        }

        /** 37：可空的条目级图像能力覆盖；旧条目为 null，保留原来源与未知状态。 */
        internal val MIGRATION_36_37 = Migration(36, 37) { database ->
            database.execSQL("ALTER TABLE provider_models ADD COLUMN vision_override INTEGER")
        }

        /** 38：视觉元数据来源独立于条目来源；旧条目保留 null，读取时兼容回退。 */
        internal val MIGRATION_37_38 = Migration(37, 38) { database ->
            database.execSQL("ALTER TABLE provider_models ADD COLUMN vision_metadata_source TEXT")
        }

        /** 39：用量台账重建。28 建表、32→33 移除；现按模型/时间聚合回补，设置页可查可清。 */
        internal val MIGRATION_38_39 = Migration(38, 39) { database ->
            database.execSQL("CREATE TABLE IF NOT EXISTS token_usage_records (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, conversation_id TEXT, model_id TEXT NOT NULL, created_at INTEGER NOT NULL, kind TEXT NOT NULL, context_tokens INTEGER NOT NULL, input_tokens INTEGER NOT NULL, output_tokens INTEGER NOT NULL, reasoning_tokens INTEGER NOT NULL, cached_tokens INTEGER NOT NULL, duration_ms INTEGER NOT NULL)")
            database.execSQL("CREATE INDEX IF NOT EXISTS index_token_usage_records_created_at ON token_usage_records (created_at)")
        }

        /** 40：侧边栏项目分组——项目表 + 会话归属列（上游 eta-flat v4.4.0 移植，本地版本链 39→40）。 */
        internal val MIGRATION_39_40 = Migration(39, 40) { database ->
            database.execSQL(
                "CREATE TABLE IF NOT EXISTS projects (" +
                    "id TEXT NOT NULL, " +
                    "name TEXT NOT NULL, " +
                    "instructions TEXT NOT NULL, " +
                    "working_dir_kind TEXT NOT NULL DEFAULT 'none', " +
                    "working_dir_path TEXT, " +
                    "created_at INTEGER NOT NULL, " +
                    "updated_at INTEGER NOT NULL, " +
                    "PRIMARY KEY(id))"
            )
            database.execSQL("ALTER TABLE conversations ADD COLUMN project_id TEXT")
            database.execSQL(
                "CREATE INDEX IF NOT EXISTS index_conversations_project_id ON conversations (project_id)"
            )
        }

        private fun createTextChunkCleanup(database: androidx.sqlite.db.SupportSQLiteDatabase) {
            mapOf("runtime_results" to "run_id", "runtime_archive_runs" to "archive_run_id",
                "runtime_inflight_runs" to "run_id", "conversation_context_checkpoints" to "conversation_id",
                "conversation_messages" to "id", "conversations" to "id")
                .plus(if (database.version >= 21 || database.query(
                    "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'roleplay_characters'"
                ).use { it.moveToFirst() }) mapOf("roleplay_characters" to "id", "roleplay_user_persona" to "id") else emptyMap())
                .forEach { (table, key) ->
                    database.execSQL("CREATE TRIGGER IF NOT EXISTS ${table}_text_cleanup AFTER DELETE ON $table " +
                        "BEGIN DELETE FROM agent_text_chunks WHERE owner_table = '$table' AND owner_id = OLD.$key; END")
                }
        }

        internal val MIGRATION_18_19 = Migration(18, 19) { database ->
            listOf("runtime_results", "runtime_archive_runs", "runtime_inflight_runs").forEach { table ->
                database.execSQL("ALTER TABLE $table ADD COLUMN context_snapshot_json TEXT NOT NULL DEFAULT ''")
                database.execSQL("ALTER TABLE $table ADD COLUMN operation TEXT NOT NULL DEFAULT 'chat'")
            }
        }

        internal val MIGRATION_6_7 = Migration(6, 7) { database ->
            database.execSQL(
                "ALTER TABLE runtime_results ADD COLUMN transcript_json TEXT NOT NULL DEFAULT '[]'"
            )
            database.execSQL(
                "ALTER TABLE runtime_archive_runs ADD COLUMN transcript_json TEXT NOT NULL DEFAULT '[]'"
            )
        }

        internal val MIGRATION_16_17 = Migration(16, 17) { database ->
            database.execSQL(
                "CREATE TABLE IF NOT EXISTS mcp_servers (" +
                    "id TEXT NOT NULL, " +
                    "name TEXT NOT NULL, " +
                    "url TEXT NOT NULL, " +
                    "enabled INTEGER NOT NULL, " +
                    "protocol_mode TEXT NOT NULL, " +
                    "authorization_type TEXT NOT NULL, " +
                    "tools_json TEXT NOT NULL, " +
                    "enabled_tool_names_json TEXT NOT NULL, " +
                    "created_at INTEGER NOT NULL, " +
                    "sort_order INTEGER NOT NULL, " +
                    "last_refreshed_at INTEGER, " +
                    "last_protocol_version TEXT, " +
                    "PRIMARY KEY(id))"
            )
        }

        internal val MIGRATION_17_18 = Migration(17, 18) { database ->
            database.execSQL("ALTER TABLE mcp_servers ADD COLUMN tools_expire_at INTEGER")
        }

        internal val MIGRATION_7_8 = Migration(7, 8) { database ->
            database.execSQL(
                "ALTER TABLE conversations ADD COLUMN " +
                    "applied_runtime_run_ids_json TEXT NOT NULL DEFAULT '[]'"
            )
        }

        internal val MIGRATION_8_9 = Migration(8, 9) { database ->
            database.execSQL(
                "ALTER TABLE provider_models ADD COLUMN source TEXT NOT NULL DEFAULT 'manual'"
            )
            database.execSQL(
                "UPDATE provider_models SET source = 'catalog' WHERE is_built_in = 1"
            )
            // 旧版“添加自定义模型”会在打开编辑框时提前落下一条空记录。
            database.execSQL("DELETE FROM provider_models WHERE TRIM(model_id) = ''")
            // 只清理由旧版“新建对话”产生、且用户从未真正使用或命名过的占位记录。
            database.execSQL(
                "DELETE FROM conversations " +
                    "WHERE title = '新对话' " +
                    "AND TRIM(history_json) = '[]' " +
                    "AND TRIM(applied_runtime_run_ids_json) = '[]' " +
                    "AND NOT EXISTS (" +
                    "SELECT 1 FROM conversation_messages " +
                    "WHERE conversation_messages.conversation_id = conversations.id)"
            )
            database.execSQL(
                "DELETE FROM conversation_state WHERE selected_conversation_id NOT IN " +
                    "(SELECT id FROM conversations)"
            )
        }

        internal val MIGRATION_9_10 = Migration(9, 10) { database ->
            database.execSQL(
                "ALTER TABLE conversations ADD COLUMN " +
                    "reasoning_effort TEXT NOT NULL DEFAULT 'default'"
            )
            database.execSQL(
                "UPDATE conversations SET reasoning_effort = " +
                    "CASE WHEN thinking_enabled = 1 THEN 'default' ELSE 'off' END"
            )
            database.execSQL(
                "ALTER TABLE provider_models ADD COLUMN " +
                    "reasoning_capabilities_json TEXT NOT NULL DEFAULT 'null'"
            )
        }

        internal val MIGRATION_10_11 = Migration(10, 11) { database ->
            database.execSQL(
                "CREATE TABLE IF NOT EXISTS conversation_context_checkpoints (" +
                    "conversation_id TEXT NOT NULL, " +
                    "history_json TEXT NOT NULL, " +
                    "PRIMARY KEY(conversation_id), " +
                    "FOREIGN KEY(conversation_id) REFERENCES conversations(id) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE)"
            )
            database.execSQL(
                "INSERT INTO conversation_context_checkpoints (conversation_id, history_json) " +
                    "SELECT id, history_json FROM conversations"
            )
            // SQL 内搬移完整正文；后续分块迁移负责行大小，不能因旧字段过大丢弃历史。
            database.execSQL("UPDATE conversations SET history_json = '[]'")
        }

        internal val MIGRATION_11_12 = Migration(11, 12) { database ->
            database.execSQL(
                "ALTER TABLE conversation_messages ADD COLUMN " +
                    "is_edited INTEGER NOT NULL DEFAULT 0"
            )
        }

        internal val MIGRATION_12_13 = Migration(12, 13) { database ->
            database.execSQL(
                "ALTER TABLE model_providers ADD COLUMN " +
                    "hosted_web_search_enabled INTEGER NOT NULL DEFAULT 0"
            )
        }

        internal val MIGRATION_13_14 = Migration(13, 14) { database ->
            database.execSQL(
                "ALTER TABLE runtime_archive_runs ADD COLUMN " +
                    "user_image_previews_json TEXT NOT NULL DEFAULT '[]'"
            )
        }

        internal val MIGRATION_14_15 = Migration(14, 15) { database ->
            database.execSQL(
                "ALTER TABLE provider_models ADD COLUMN context_window_override INTEGER"
            )
            database.execSQL(
                "ALTER TABLE provider_models ADD COLUMN reasoning_override INTEGER"
            )
            database.execSQL(
                "ALTER TABLE provider_models ADD COLUMN " +
                    "reasoning_capabilities_override_json TEXT NOT NULL DEFAULT 'null'"
            )
        }

        internal val MIGRATION_15_16 = Migration(15, 16) { database ->
            database.execSQL(
                "CREATE TABLE IF NOT EXISTS runtime_inflight_runs (" +
                    "run_id TEXT NOT NULL, " +
                    "owner_instance_id TEXT NOT NULL, " +
                    "handoff_id TEXT NOT NULL, " +
                    "handoff_source TEXT NOT NULL, " +
                    "handoff_payload TEXT NOT NULL, " +
                    "dismiss_entry_surface INTEGER NOT NULL, " +
                    "created_at INTEGER NOT NULL, " +
                    "updated_at INTEGER NOT NULL, " +
                    "PRIMARY KEY(run_id))"
            )
            database.execSQL(
                "CREATE TABLE IF NOT EXISTS runtime_inflight_events (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "run_id TEXT NOT NULL, " +
                    "sort_index INTEGER NOT NULL, " +
                    "event_json TEXT NOT NULL, " +
                    "FOREIGN KEY(run_id) REFERENCES runtime_inflight_runs(run_id) " +
                    "ON UPDATE NO ACTION ON DELETE CASCADE)"
            )
            database.execSQL(
                "CREATE INDEX IF NOT EXISTS index_runtime_inflight_events_run_id " +
                    "ON runtime_inflight_events(run_id)"
            )
            database.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS " +
                    "index_runtime_inflight_events_run_id_sort_index " +
                    "ON runtime_inflight_events(run_id, sort_index)"
            )
        }
    }
}
