package dev.folia.data.analysis

import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 3→4 的补写：已经带着 MODEL 拍点的行不该再被当成「没算过」。
 *
 * AutoMigration 只能给新列填常量默认值（PENDING），但 v3 里确实有跑完节拍的曲目；
 * 不补这一句，它们会被整库重算一遍（一首几十秒，几百首就是几小时）。
 *
 * 必须是**顶层类**：Room 的 KSP 处理器在 `@Database` 注解里解析嵌套的 spec 类时
 * 会报 `MissingType`（Kotlin 2.4 + KSP2 下复现），顶层声明就正常。
 */
class BeatStatusMigration : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "UPDATE track_feature_profile SET beatStatus = 'COMPLETED' WHERE beatSource = 'MODEL'",
        )
    }
}
