package com.haebi.focuslock.data

data class AppUsage(
    val id: String,
    val name: String,
    val category: String,
    val minutes: Int,
    val launches: Int,
    val lastUsed: String,
    val symbol: String,
    val tint: Long,
    val packageName: String? = null,
    val foregroundMillis: Long = 0L
)
