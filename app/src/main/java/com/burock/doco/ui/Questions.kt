package com.burock.doco.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import com.burock.doco.R

/** What the app asks about before it does something that cannot be taken back. */
enum class Question(@StringRes val title: Int, @StringRes val action: Int, vararg val texts: Int) {
    RESET(R.string.reset_title, R.string.reset_do, R.string.reset_what, R.string.reset_kept),
    CLEAR_HISTORY(R.string.dl_clear, R.string.dl_clear_title, R.string.dl_clear_ask),
}

/** Explains what will happen; only the button with the action does it. */
@Composable
fun ConfirmPanel(question: Question, centered: Boolean, onClose: () -> Unit, onConfirm: () -> Unit) = OverlayPanel(
    stringResource(R.string.section, stringResource(question.title)), if (centered) Place.CENTER else Place.BOTTOM, onClose,
) { _, _ ->
    question.texts.forEach { DocoText(stringResource(it), color = LocalDocoColors.current.muted, size = 12, lineHeight = 20.sp) }
    DocoButton(stringResource(R.string.cancel), Modifier.fillMaxWidth(), onClick = onClose)
    DocoButton(stringResource(question.action), Modifier.fillMaxWidth(), accent = true, onClick = onConfirm)
}
