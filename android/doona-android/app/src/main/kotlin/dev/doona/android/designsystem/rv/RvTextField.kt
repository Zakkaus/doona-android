package dev.doona.android.designsystem.rv

import android.annotation.SuppressLint
import android.content.ClipDescription
import android.os.PersistableBundle
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.AndroidClipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextRange

/** The fields of one form, [RvSpace.fieldGap] apart, each with its label over it and its message under it. */
@Composable
internal fun RvFieldStack(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(RvSpace.fieldGap), content = content)
}

/** [accept] gives what the field takes of a text typed or pasted into it; null takes all of it. */
@Immutable
internal data class RvFieldInputOptions(
    val enabled: Boolean = true,
    val keyboard: KeyboardOptions = KeyboardOptions.Default,
    val onAction: KeyboardActionHandler? = null,
    val lines: Int = 1,
    val sensitive: Boolean = false,
    val accept: ((String) -> String)? = null,
)

private val DefaultFieldInputOptions = RvFieldInputOptions()

/**
 * A text field of one line, or of up to [RvFieldInputOptions.lines] that wrap its value (a share link), then scroll
 * inside the field. The [label] sits over the field in secondary ink; it is null when the title right above
 * already names the field, and [name] then names it for a screen reader. The field is the search pill's shape
 * (measured §4) on the segmented control's track, which reads on the page, on a card and in a sheet, holding [value] in
 * 19 sp (the stat value, measured §11) or [placeholder] in secondary ink; under it [supporting] text, or [error] in the
 * error hue, which also marks it for a screen reader; no approved page outlines an error, so the message alone shows
 * it. Focused, the field is ringed in the accent and
 * the cursor is the accent. Label, field and message are one target, as Material's field is; [trailing] (a clear or
 * paste button) sits inside the field's end. Disabled, the whole field is at [RvAlpha.DISABLED] and takes no input.
 * Label, field and message are measured as one part of the page ([RvPart.FIELD]). A custom [heading] sits in that same
 * block, outside the input's tap target and disabled opacity. A field of more than one line keeps the pill's ends as
 * rounded corners and its text [RvControlSize.fieldInset] from its top and bottom, so one line of it is as tall as the
 * single-line field.
 */
@Composable
internal fun RvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String?,
    modifier: Modifier = Modifier,
    name: String? = null,
    placeholder: String? = null,
    supporting: String? = null,
    error: String? = null,
    input: RvFieldInputOptions = DefaultFieldInputOptions,
    heading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) = RvSensitiveClipboard(input.sensitive) {
    val colors = Rv.colors
    val size = RvControlSize
    val lines = input.lines
    val enabled = input.enabled
    val shape = if (lines == 1) CircleShape else RoundedCornerShape(size.field / 2)
    val inset = if (lines == 1) RvSpace.none else size.fieldInset
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val ring = if (focused && enabled) colors.positive else null
    val text = rememberRvFieldText(value, onValueChange, input.accept)
    val inView = rememberRvFieldInView(focused)
    val empty = text.state.text.isEmpty()
    RvFieldBlock(heading) { block ->
        BasicTextField(
            text.state,
            modifier
                .fillMaxWidth()
                .then(block)
                .then(inView.field)
                .graphicsLayer { alpha = if (enabled) 1f else RvAlpha.DISABLED }
                .fieldSemantics(label, name, error),
            enabled = enabled,
            inputTransformation = text.input,
            textStyle = Rv.type.field.copy(color = colors.text),
            // Names, addresses and patterns: the keyboard's corrections would change them.
            keyboardOptions = input.keyboard.copy(autoCorrectEnabled = false),
            onKeyboardAction = input.onAction,
            lineLimits = if (lines == 1) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(maxHeightInLines = lines),
            interactionSource = source,
            cursorBrush = SolidColor(colors.positive),
            outputTransformation = rememberRvScripted(),
            decorator = TextFieldDecorator { field ->
                Column {
                    if (label != null) {
                        RvText(label, Rv.type.rowSub, Modifier.padding(horizontal = RvSpace.rowPadding), color = colors.textSecondary)
                        Spacer(Modifier.height(RvSpace.noteGap))
                    }
                    Row(
                        inView.box
                            .fillMaxWidth()
                            .heightIn(min = size.field)
                            .clip(shape)
                            .background(colors.segmentTrack)
                            .then(ring?.let { Modifier.border(size.fieldRing, it, shape) } ?: Modifier)
                            .padding(start = RvSpace.rowPadding, end = if (trailing != null) size.fieldTrailing else RvSpace.rowPadding, top = inset, bottom = inset),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (empty && placeholder != null) RvText(placeholder, Rv.type.field, color = colors.textSecondary)
                            field()
                        }
                        trailing?.invoke()
                    }
                    // A message comes and goes as a row does, its gap with it; another in its place fades through.
                    RvItems(listOfNotNull((error ?: supporting)?.let { it to (error != null) }), { FIELD_MESSAGE }) { message ->
                        RvFadeThrough(message, "field message", alignment = Alignment.TopStart) { (text, isError) -> RvFieldMessage(text, error = isError) }
                    }
                }
            },
        )
    }
}

@Composable
private fun RvFieldBlock(heading: (@Composable () -> Unit)?, field: @Composable (Modifier) -> Unit) {
    val block = Modifier.testTag(RvPart.FIELD)
    if (heading == null) {
        field(block)
    } else {
        Column(block) {
            heading()
            Spacer(Modifier.height(RvSpace.noteGap))
            field(Modifier)
        }
    }
}

private fun Modifier.fieldSemantics(label: String?, name: String?, error: String?) = semantics {
    if (label == null && name != null) contentDescription = name
    if (error != null) error(error)
}

/** Marks selections from a credential-bearing field before Android can show a clipboard preview. */
@Composable
internal fun RvSensitiveClipboard(sensitive: Boolean = true, content: @Composable () -> Unit) {
    // Compose's fields take no other kind: they read the clipboard manager off it for the selection's menu.
    val clipboard = LocalClipboard.current as? AndroidClipboard
    if (!sensitive || clipboard == null) {
        content()
        return
    }
    val guarded = remember(clipboard) { SensitiveClipboard(clipboard) }
    CompositionLocalProvider(LocalClipboard provides guarded, content = content)
}

private class SensitiveClipboard(private val clipboard: AndroidClipboard) : AndroidClipboard by clipboard {
    @SuppressLint("InlinedApi") // Before Android 13 the extra is ignored.
    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        clipEntry?.clipData?.description?.let { description ->
            description.extras = (description.extras ?: PersistableBundle()).apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        clipboard.setClipEntry(clipEntry)
    }
}

/**
 * The message under a field or a form's card: [text] in the row's 17 sp, on the card's content inset, [RvSpace.noteGap]
 * under what it describes, in the error hue when it is an [error] (else in secondary ink), wrapping to as many lines as
 * it needs: a message is never cut, since an ellipsis drops the why or the example (DNS 自訂's at fs200, 2026-11-26).
 * [RvTextField] sets its supporting and error text with it; a form whose choice cannot be saved says why with it under
 * that choice's card (依 App's 至少要勾選一個 App). [keepWords] false for a message that quotes a name ([RvText]'s).
 */
@Composable
internal fun RvFieldMessage(text: String, modifier: Modifier = Modifier, error: Boolean = true, keepWords: Boolean = true) {
    val pad = Modifier.padding(start = RvSpace.rowPadding, end = RvSpace.rowPadding, top = RvSpace.noteGap)
    RvText(text, Rv.type.rowSub, modifier.then(pad), color = if (error) Rv.colors.error else Rv.colors.textSecondary, maxLines = Int.MAX_VALUE, keepWords = keepWords)
}

/** Why a page's bottom action is off, over its button: [RvFieldMessage], growing in and out as a row does; null shows none. */
@Composable
internal fun RvActionHint(text: String?) =
    RvItems(listOfNotNull(text), { FIELD_MESSAGE }) { RvFieldMessage(it, Modifier.padding(bottom = RvSpace.noteApart), keepWords = false) }

/** [RvTextField]'s one message row. */
private val FIELD_MESSAGE = Any()

/** What the user types, with every run of CJK set in Noto as [RvText] sets it; the text itself is unchanged. */
@Composable
internal fun rememberRvScripted(): OutputTransformation {
    val style = Rv.type.field
    return remember(style) {
        OutputTransformation {
            for (run in style.scripted(toString()).spanStyles) addStyle(run.item, run.start, run.end)
        }
    }
}

/**
 * The [state] of a field whose text its caller owns as a string, as the value-based field had it: an edit reaches the
 * caller as it is made ([input]), and a text the caller sets (a reset, a pasted link) goes into the
 * field, its selection kept where it still fits. The caller's text can come back late, so one the field handed it and
 * it has not echoed yet ([sent]) is an echo, as in [RvSourceField].
 */
@Stable
internal class RvFieldText(initial: String, accept: ((String) -> String)?, onChange: (String) -> Unit) {
    /** The caller's text as the field last saw it. */
    private var caller = initial

    /** The texts handed to the caller that it has not echoed yet, oldest first. */
    private val sent = ArrayDeque<String>()

    // The cursor starts before the text, where the value-based field put it, not after it, which scrolls a long line to its end.
    val state = TextFieldState(initial, TextRange.Zero)
    val input = InputTransformation {
        val typed = toString()
        val text = accept?.invoke(typed) ?: typed
        if (originalText.contentEquals(text)) {
            if (text != typed) revertAllChanges()
            return@InputTransformation
        }
        if (text != typed) replace(0, length, text)
        if (sent.size == SENT_MAX) sent.removeFirst()
        sent.addLast(text)
        onChange(text)
    }

    /** The caller's [value] after a composition: one it set goes into the field. */
    fun follow(value: String) {
        if (value == caller) return
        caller = value
        val echo = sent.indexOf(value)
        if (echo >= 0) {
            repeat(echo + 1) { sent.removeFirst() }
            return
        }
        sent.clear()
        if (state.text.contentEquals(value)) return
        state.edit {
            val kept = selection
            replace(0, length, value)
            selection = TextRange(kept.start.coerceAtMost(length), kept.end.coerceAtMost(length))
        }
    }
}

/** [RvFieldText] for [value], which it follows after each composition. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberRvFieldText(value: String, onValueChange: (String) -> Unit, accept: ((String) -> String)? = null): RvFieldText {
    val change by rememberUpdatedState(onValueChange)
    val field = remember { RvFieldText(value, accept) { change(it) } }
    SideEffect { field.follow(value) }
    // An undo skips the input transformation, so the caller would not hear of it.
    LaunchedEffect(field) { snapshotFlow { field.state.text }.collect { field.state.undoState.clearHistory() } }
    return field
}

/** A link field's placeholder: the scheme a subscription link starts with. */
internal const val RV_LINK_PLACEHOLDER = "https://"

/** A node link field's placeholder: the scheme most share links start with. */
internal const val RV_NODE_LINK_PLACEHOLDER = "vless://…"
