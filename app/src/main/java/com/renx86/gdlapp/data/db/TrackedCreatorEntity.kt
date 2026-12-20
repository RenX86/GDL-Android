package com.renx86.gdlapp.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "tracked_creators",
    indices = [
        Index(value = ["platform", "username"], unique = true),
        Index(value = ["isTracked"])
    ]
)
data class TrackedCreatorEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val platform: String,
    val username: String,
    val profileUrl: String,
    /** True = actively tracked by user; False = passive suggestion captured from downloads. */
    val isTracked: Boolean = true,
    val isDismissedSuggestion: Boolean = false,
    val lastSeenPostId: String? = null,
    val lastSeenPostDate: Long? = null,
    val lastCheckedAt: Long? = null,
    val lastError: String? = null,
    val addedAt: Long = System.currentTimeMillis()
)
