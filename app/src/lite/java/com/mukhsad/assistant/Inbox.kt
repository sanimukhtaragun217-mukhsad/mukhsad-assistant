package com.mukhsad.assistant

// The lite edition asks for no notification access
object Inbox {
    const val supported = false
    var onMessage: ((String, String) -> Unit)? = null
    fun latest(kind: String): List<String>? = null
}
