package com.nabd.ai

interface ModelCache {
    fun groqModel(): String?
    fun saveGroqModel(id: String)
    fun geminiModel(): String?
    fun saveGeminiModel(id: String)
}

enum class Kind { USER, MODEL, ERROR, SEARCH, STAGE, VIDEO }

data class Turn(
    val id: Long,
    val kind: Kind,
    val text: String,
    val explain: String? = null,
    val command: String? = null,
    val output: String? = null,
    val running: Boolean = false,
    val exitCode: Int? = null,
    val retryPrompt: String? = null,
    val provider: String? = null,
    val fallback: Boolean = false,
    val items: List<Search.Item> = emptyList(),
    val videoPath: String? = null,
    val videoUri: String? = null
)
