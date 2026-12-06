package com.manihq.linguaai.domain

/** Languages supported by the backend. Names are sent as-is, so they must match backend/app/core/languages.py. */
object Languages {
    const val AUTO_DETECT = "Auto Detect"

    val all: List<String> = listOf(
        "English", "Tamil", "Hindi", "Telugu", "Malayalam", "Kannada", "Bengali", "Marathi",
        "Gujarati", "Punjabi", "Urdu", "Spanish", "French", "German", "Italian", "Portuguese",
        "Dutch", "Russian", "Ukrainian", "Polish", "Turkish", "Greek", "Swedish", "Arabic",
        "Hebrew", "Persian", "Chinese (Simplified)", "Chinese (Traditional)", "Japanese", "Korean",
        "Thai", "Vietnamese", "Indonesian", "Malay", "Filipino", "Swahili",
    )

    val sources: List<String> = listOf(AUTO_DETECT) + all
    val targets: List<String> = all

    const val DEFAULT_SOURCE = "English"
    const val DEFAULT_TARGET = "Tamil"

    /** Matches the backend's MAX_INPUT_CHARS default. The server stays the source of truth. */
    const val MAX_INPUT_CHARS = 5000
}
