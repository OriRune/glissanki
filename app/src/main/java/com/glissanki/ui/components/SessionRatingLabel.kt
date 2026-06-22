package com.glissanki.ui.components

import com.glissanki.domain.model.SessionRating

/** Display label for a [SessionRating], e.g. "Hard", "Normal", "Easy". */
internal fun SessionRating.label(): String = name.lowercase().replaceFirstChar { it.uppercase() }
