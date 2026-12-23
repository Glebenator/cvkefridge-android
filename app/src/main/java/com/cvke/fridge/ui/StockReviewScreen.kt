// Compare stock changes in memory and show what both phones will save.
package com.cvke.fridge.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.cvke.fridge.R
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.household.LogConflict
import com.cvke.fridge.household.Replaced
import com.cvke.fridge.household.StockDecision
import com.cvke.fridge.household.StockReview
import com.cvke.fridge.household.StockSide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun StockReviewScreen(
    review: StockReview,
    foods: FoodTable?,
    onClose: () -> Unit,
    onConfirm: (StockDecision) -> Unit,
) {
    val answers = retain(review) { mutableStateMapOf<String, String>() }
    var request by retain(review) { mutableStateOf<Map<String, String>?>(null) }
    var preview by retain(review) { mutableStateOf<StockDecision?>(null) }
    var failed by retain(review) { mutableStateOf(false) }
    val scroll = key(request != null) { rememberLazyListState() }
    var details by retain(review) { mutableStateOf<StockSide?>(null) }
    val selected = request
    val result = preview
    LaunchedEffect(review, selected) {
        if (selected != null && result == null && !failed) {
            try {
                preview = withContext(Dispatchers.Default) { review.preview(selected) }
            } catch (_: LogConflict) {
                failed = true
            }
        }
    }
    details?.let { side ->
        StockDetails(side, foods) { details = null }
        return
    }
    fun back() {
        if (selected == null) return onClose()
        request = null
        preview = null
        failed = false
    }
    BackHandler(onBack = ::back)
    val title = if (selected == null) R.string.review_title else R.string.review_result
    SubScreen(stringResource(title), ::back, null, "review_screen", bottomBar = {
        FormButtons {
            if (selected == null) {
                Button(
                    onClick = {
                        preview = null
                        failed = false
                        request = answers.toMap()
                    },
                    enabled = answers.size == review.choices.size + review.codes.size,
                    modifier = Modifier.testTag("review_preview"),
                ) { Text(stringResource(R.string.review_preview)) }
            } else {
                TextButton(::back, Modifier.testTag("review_change")) { Text(stringResource(R.string.review_change)) }
                if (result != null) Button({ onConfirm(result) }, Modifier.testTag("review_confirm")) {
                    Text(stringResource(R.string.review_confirm))
                }
            }
        }
    }) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxWidth().testTag("review_list"),
            state = scroll,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (selected == null) {
                item { Text(stringResource(R.string.review_start)) }
                items(review.choices) { choice ->
                    val key = choice.key
                    val here = review.local.summary.digest
                    val there = review.peer.summary.digest
                    val metadata = choice.here.product != choice.there.product
                    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Heading(choice.name)
                        val once = choice.once
                        if (once != null) {
                            Option(R.string.review_once, "review_once", answers[key] == once, { answers[key] = once }) {
                                StockDescription(choice.here, metadata, foods, choice.there)
                            }
                            DetailsButton(choice.here, metadata) { details = choice.here }
                        } else {
                            Option(R.string.review_keep_here, "review_here", answers[key] == here, { answers[key] = here }) {
                                StockDescription(choice.here, metadata, foods, choice.there)
                            }
                            DetailsButton(choice.here, metadata) { details = choice.here }
                            Option(R.string.review_keep_there, "review_there", answers[key] == there, { answers[key] = there }) {
                                StockDescription(choice.there, metadata, foods, choice.here)
                            }
                            DetailsButton(choice.there, metadata) { details = choice.there }
                        }
                        choice.empty?.takeUnless { once != null && it == choice.here.actions.singleOrNull()?.body }?.let {
                            Option(null, "review_empty", answers[key] == StockReview.EMPTY, { answers[key] = StockReview.EMPTY }) {
                                Text(stringResource(R.string.review_both_used, quantityText(it.quantity, choice.here.product?.unit)))
                            }
                        }
                    }
                }
                items(review.codes) { code ->
                    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Heading(stringResource(R.string.review_code, code.code))
                        Text(stringResource(R.string.review_code_help))
                        Option(null, "barcode_here", answers[code.key] == code.here.id, { answers[code.key] = code.here.id }) {
                            Text(stringResource(R.string.review_code_here, code.here.name))
                            Text(stringResource(unitName(code.here.unit)))
                        }
                        Option(null, "barcode_there", answers[code.key] == code.there.id, { answers[code.key] = code.there.id }) {
                            Text(stringResource(R.string.review_code_there, code.there.name))
                            Text(stringResource(unitName(code.there.unit)))
                        }
                    }
                }
            } else if (failed) {
                item { Text(stringResource(R.string.review_error), color = MaterialTheme.colorScheme.error) }
            } else if (result == null) {
                item { LoadingRow() }
            } else {
                item { Text(stringResource(R.string.review_result_note)) }
                items(review.choices.size) { index ->
                    val choice = review.choices[index]
                    val side = result.stock.getValue(choice.key)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Heading(side.product?.name ?: choice.name)
                        val change = result.changes[index]
                        val replace = when (change.replaced) {
                            Replaced.ONCE -> R.string.review_keep_once
                            Replaced.THERE -> R.string.review_replace_there
                            Replaced.HERE -> R.string.review_replace_here
                            else -> null
                        }
                        if (replace != null) Text(stringResource(replace), style = MaterialTheme.typography.bodyMedium)
                        if (change.includesOther) Text(stringResource(R.string.review_includes_other))
                        val metadata = choice.here.product != choice.there.product
                        StockDescription(side, metadata, foods)
                        DetailsButton(side, metadata) { details = side }
                        if (side.product == null && choice.here.product != null) {
                            Text(stringResource(R.string.review_photo), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                items(review.codes.size) { index -> Text(result.changes[review.choices.size + index].description()) }
            }
        }
    }
}

@Composable
private fun DetailsButton(side: StockSide, metadata: Boolean, onClick: () -> Unit) {
    if (metadata || side.batches.size > 2 || side.actions.size > 2) {
        TextButton(onClick) { Text(stringResource(R.string.review_details)) }
    }
}

@Composable
private fun Heading(name: String) {
    Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun Option(label: Int?, tag: String, selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    SurfaceCard(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = onClick).testTag(tag),
        prominent = selected,
    ) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RadioButton(selected, onClick = null)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (label != null) Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
                content()
            }
        }
    }
}
