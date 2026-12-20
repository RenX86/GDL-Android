package com.renx86.gdlapp.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

object DiscoveredPostStatus {
    const val NEW = "NEW"
    const val DOWNLOADED = "DOWNLOADED"
    const val DISMISSED = "DISMISSED"
}

@Entity(
    tableName = "discovered_posts",
    foreignKeys = [
        ForeignKey(
            entity = TrackedCreatorEntity::class,
            parentColumns = ["id"],
            childColumns = ["creatorId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["creatorId", "postId"], unique = true),
        Index(value = ["creatorId", "status"]),
        Index(value = ["postDate"])
    ]
)
data class DiscoveredPostEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val creatorId: Long,
    val postId: String,
    val shortId: String,
    val postUrl: String,
    val contentType: String,
    val thumbnailUrl: String? = null,
    val caption: String = "",
    val mediaCount: Int = 1,
    val postDate: Long = 0L,
    val isPinned: Boolean = false,
    val status: String = DiscoveredPostStatus.NEW,
    val discoveredAt: Long = System.currentTimeMillis()
)
