package com.glissanki.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.glissanki.R
import com.glissanki.domain.model.SessionRating

/** Display label for a [SessionRating], e.g. "Hard", "Normal", "Easy". */
@Composable
internal fun SessionRating.label(): String = when (this) {
    SessionRating.HARD   -> stringResource(R.string.session_rating_hard)
    SessionRating.NORMAL -> stringResource(R.string.session_rating_normal)
    SessionRating.EASY   -> stringResource(R.string.session_rating_easy)
}
