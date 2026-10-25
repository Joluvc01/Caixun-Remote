package com.joluvc01.tvremote.media

data class MediaItem(
    val id: String,
    val uri: String,
    val name: String,
    val mime: String,
    val size: Long,
    val durationMs: Long,
)
