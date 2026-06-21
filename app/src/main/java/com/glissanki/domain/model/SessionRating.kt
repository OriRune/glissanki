package com.glissanki.domain.model

enum class SessionRating {
    HARD,
    NORMAL,
    EASY;

    companion object {
        val DEFAULT = NORMAL
    }
}
