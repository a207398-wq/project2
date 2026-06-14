package com.example.project2

import androidx.room.Entity
import androidx.room.PrimaryKey

// 这是一张名为 records 的数据表，用来存放你的记录
@Entity(tableName = "records")
data class RecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0, // 自动生成的序号
    val title: String,                                // 标题
    val description: String,                          // 内容描述
    val timestamp: Long = System.currentTimeMillis()  // 存储时间
)