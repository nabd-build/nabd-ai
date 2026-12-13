package com.nabd.ai

enum class Kind { USER, MODEL, ERROR }

data class Turn(
    val id: Long,
    val kind: Kind,
    val text: String,
    val explain: String? = null,
    val command: String? = null,
    val output: String? = null,
    val running: Boolean = false,
    val retryPrompt: String? = null
)
