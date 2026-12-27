package com.hurleywong.liverecord

import org.junit.Assert.*
import org.junit.Test

class BackupValidatorTest {
    @Test
    fun acceptsValidAndroidBackupWithAndWithoutSequenceTable() {
        BackupValidator.validate(setOf("android_metadata", "records", "albums", "sqlite_sequence"))
        BackupValidator.validate(setOf("android_metadata", "records", "albums"))
    }

    @Test
    fun rejectsIosDatabaseWithoutAndroidMetadataOrWithWatchlist() {
        val e1 = assertThrows(UnsupportedBackupException::class.java) {
            BackupValidator.validate(setOf("records", "albums", "sqlite_sequence"))
        }
        assertTrue(e1.message!!.contains("不支持导入 iOS 数据库"))

        val e2 = assertThrows(UnsupportedBackupException::class.java) {
            BackupValidator.validate(setOf("records", "albums", "watchlist", "android_metadata"))
        }
        assertTrue(e2.message!!.contains("不支持导入 iOS 数据库"))
    }

    @Test
    fun rejectsUnrelatedSqliteDatabase() {
        assertThrows(UnsupportedBackupException::class.java) {
            BackupValidator.validate(setOf("android_metadata", "other_table"))
        }
    }
}
