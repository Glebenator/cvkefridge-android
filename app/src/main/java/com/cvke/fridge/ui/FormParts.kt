package com.cvke.fridge.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cvke.fridge.R
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.DateType
import com.cvke.fridge.core.ExpiryDate
import com.cvke.fridge.core.ExpirySource
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.RejectionReason
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.inventory.ExpiryInput
import com.cvke.fridge.inventory.ScannedDate
import com.cvke.fridge.ui.theme.Size
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.Json

/**
 * A screen above the tabs: a top app bar with the [title] and a button that goes back, the [content], and the
 * snackbar at the bottom edge. The screen stays above the keyboard. A form has a close button ([close]), and its
 * buttons are in the [bottomBar]. A screen that puts the [snackbar] in a different place gives null.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubScreen(
    title: String,
    onBack: () -> Unit,
    snackbar: SnackbarHostState?,
    tag: String,
    modifier: Modifier = Modifier,
    close: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier.fillMaxSize().imePadding().testTag(tag),
        topBar = {
            TopAppBar(
                title = { Text(title, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onBack, Modifier.testTag("back")) {
                        Icon(
                            painterResource(if (close) R.drawable.ic_close else R.drawable.ic_arrow_back),
                            contentDescription = stringResource(if (close) R.string.action_close else R.string.action_back),
                        )
                    }
                },
                actions = actions,
            )
        },
        bottomBar = bottomBar,
        snackbarHost = { snackbar?.let { NoticeHost(it) } },
        contentWindowInsets = WindowInsets.safeDrawing,
        content = content,
    )
}

/** The fields of a form, in a column that scrolls. The lines stay short on a wide screen. */
@Composable
fun FormColumn(padding: PaddingValues, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier.widthIn(max = Size.contentMax).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** The bar with the buttons of a form, at the bottom edge. The buttons go to a second line when the bar is narrow. */
@Composable
fun FormButtons(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        FlowRow(
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) { content() }
    }
}

/** The loading line or the failed load, in the place of the content of a screen above the tabs. */
@Composable
fun NotReady(state: FridgeUiState, onTryAgain: () -> Unit, padding: PaddingValues) {
    Box(Modifier.padding(padding).fillMaxSize().padding(16.dp), contentAlignment = Alignment.TopCenter) {
        if (state is FridgeUiState.LoadFailed) {
            LoadFailed(onTryAgain)
        } else {
            LoadingRow(Modifier.padding(top = 32.dp).testTag("loading"))
        }
    }
}

/**
 * A field that opens a list of values. It shows the selected value.
 *
 * @param optionTag The test tag of an option.
 * @param footer More items below the values. It gets a function that closes the list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> SelectField(
    label: String,
    value: String,
    options: List<T>,
    optionLabel: @Composable (T) -> String,
    optionTag: (T) -> String,
    onSelect: (T) -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    footer: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth().testTag(tag),
            readOnly = true,
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            supportingText = error?.let { { Text(it) } },
            isError = error != null,
            singleLine = true,
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionLabel(option)) },
                    onClick = {
                        open = false
                        onSelect(option)
                    },
                    modifier = Modifier.testTag(optionTag(option)),
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
            if (footer != null) {
                HorizontalDivider()
                footer { open = false }
            }
        }
    }
}

@Composable
internal fun CategorySelectField(category: Category, onSelect: (Category) -> Unit) {
    SelectField(
        label = stringResource(R.string.field_category),
        value = stringResource(category.label()),
        options = Category.entries,
        optionLabel = { stringResource(it.label()) },
        optionTag = { "category_option_${it.key}" },
        onSelect = onSelect,
        tag = "field_category",
    )
}

@Composable
internal fun UnitSelectField(unit: MeasureUnit?, modifier: Modifier = Modifier, onSelect: (MeasureUnit?) -> Unit) {
    SelectField(
        label = stringResource(R.string.field_unit),
        value = stringResource(unitName(unit)),
        options = listOf<MeasureUnit?>(null) + MeasureUnit.entries,
        optionLabel = { stringResource(unitName(it)) },
        optionTag = { "unit_option_${it?.key ?: "none"}" },
        onSelect = onSelect,
        tag = "field_unit",
        modifier = modifier,
    )
}

@Composable
internal fun NoteField(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    tag: String = "field_note",
    minLines: Int = 3,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth().testTag(tag),
        label = { Text(stringResource(R.string.field_note)) },
        placeholder = { Text(stringResource(R.string.field_note_placeholder)) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        minLines = minLines,
    )
}

/** Apply the date accepted in the scanner to its form before consuming the result. */
@Composable
internal fun ScannedDateEffect(viewModel: FridgeViewModel, token: String, onDate: (ScannedDate) -> Unit) {
    val dates by viewModel.scannedDates.collectAsStateWithLifecycle()
    val scanned = dates[token]
    LaunchedEffect(token, scanned) {
        if (scanned != null) {
            onDate(scanned)
            viewModel.scannedDateRead(token)
        }
    }
}

internal data class FormSubmission(val token: String, val saving: Boolean, val failed: FormWrite.Failed?)

@Composable
internal fun rememberFormSubmission(viewModel: FridgeViewModel, onSaved: () -> Unit): FormSubmission {
    val token = rememberSaveable { UUID.randomUUID().toString() }
    val write = viewModel.formWrite.collectAsStateWithLifecycle().value
    LaunchedEffect(token, write) {
        if (write == FormWrite.Saved(token)) {
            viewModel.formWriteRead(token)
            onSaved()
        }
    }
    return FormSubmission(token, write == FormWrite.Saving(token), (write as? FormWrite.Failed)?.takeIf { it.token == token })
}

@Composable
internal fun EditFormScreen(
    title: String,
    tag: String,
    snackbar: SnackbarHostState,
    submission: FormSubmission,
    onClose: () -> Unit,
    onSave: () -> Unit,
    fields: @Composable ColumnScope.() -> Unit,
) {
    SubScreen(title, onClose, snackbar, tag, close = true, bottomBar = {
        FormButtons {
            Button(onClick = { if (!submission.saving) onSave() }, Modifier.testTag("save"), enabled = !submission.saving) {
                Text(stringResource(R.string.action_save))
            }
        }
    }) { padding ->
        FormColumn(padding) {
            fields()
            submission.failed?.let { SaveFailedNote(it.reason) }
        }
    }
}

@Composable
internal fun NameField(
    value: String,
    onValueChange: (String) -> Unit,
    nameError: String?,
    modifier: Modifier = Modifier,
    area: Boolean = false,
    imeAction: ImeAction = ImeAction.Done,
    supportingContent: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().semantics { if (nameError != null) error(nameError) }
            .testTag(if (area) "field_area_name" else "field_name"),
        label = { Text(stringResource(R.string.field_name)) },
        supportingText = if (nameError == null) supportingContent else {
            { Text(nameError, Modifier.testTag(if (area) "error_area_name" else "error_name")) }
        },
        isError = nameError != null,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = imeAction),
        singleLine = true,
    )
}

@Composable
internal fun <T> RadioOptionList(
    options: Iterable<T>,
    selected: T,
    optionLabel: @Composable (T) -> String,
    optionTag: (T) -> String,
    onSelect: (T) -> Unit,
    labelColor: Color = Color.Unspecified,
) {
    Column(Modifier.selectableGroup()) {
        options.forEach { option ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(selected = option == selected, role = Role.RadioButton) { onSelect(option) }
                    .testTag(optionTag(option)),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = option == selected, onClick = null)
                Text(optionLabel(option), color = labelColor, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
internal fun <T> SegmentedChoices(
    options: List<T>,
    selected: T,
    optionLabel: @Composable (T) -> String,
    optionTag: (T) -> String,
    onSelect: (T) -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth().height(IntrinsicSize.Min).testTag(tag)) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                // Keep all buttons the same height when a label wraps at large font sizes.
                modifier = Modifier.fillMaxHeight().testTag(optionTag(option)),
                label = { Text(optionLabel(option), textAlign = TextAlign.Center) },
            )
        }
    }
}

/** A field that shows a value and opens a dialog when the person selects it. It has the look of the text fields. */
@Composable
fun PickerField(
    label: String,
    value: String,
    onClick: () -> Unit,
    tag: String,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
) {
    val source = remember { MutableInteractionSource() }
    val click by rememberUpdatedState(onClick)
    // A text field that is read-only gives its taps to the interaction source.
    LaunchedEffect(source) { source.interactions.collect { if (it is PressInteraction.Release) click() } }
    OutlinedTextField(
        value = value,
        onValueChange = {},
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                role = Role.Button
                onClick {
                    click()
                    true
                }
            }
            .testTag(tag),
        readOnly = true,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = { Icon(painterResource(icon), contentDescription = null) },
        supportingText = supportingText?.let { { Text(it) } },
        interactionSource = source,
    )
}

/** The quantity field: a number with the decimal keyboard. The [unit] shows after the number when the field has one. */
@Composable
fun QuantityField(
    value: String,
    onChange: (String) -> Unit,
    errorText: String?,
    modifier: Modifier = Modifier,
    unit: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth().semantics { if (errorText != null) error(errorText) }.testTag("field_quantity"),
        label = { Text(stringResource(R.string.field_quantity), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        suffix = unit?.let { { Text(it) } },
        supportingText = errorText?.let { { Text(it, Modifier.testTag("error_quantity")) } },
        isError = errorText != null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        singleLine = true,
    )
}

/**
 * The expiry date of a form. The field shows the date and says if it is an estimated date. A tap opens the date
 * picker for the printed date. "Scan date" opens the date scanner, which reads the printed date with the camera. The
 * other buttons below select no expiry date, or the estimated date again. Such a button is there only when it changes
 * the date.
 *
 * A printed date has the date type below it: what the package says about the date (ADR 0014 in the cvkefridge
 * repository). It is "Use by", "Best before", or "Not known", and it starts as "Not known". An estimated date and a
 * chosen date have no date type, so the control is not there for them.
 *
 * @param expiry The expiry date that the form saves now.
 * @param dateType The date type of the form. It shows for a printed date only.
 * @param onDateTypeChange The person selected a date type.
 * @param suggested The estimated date, or null when there is no estimate.
 * @param estimateHint Where the estimate comes from, or null.
 * @param printedNote The text below a printed date in the place of the usual text, for example that the date came from
 *   the barcode, or null.
 */
@Composable
fun ExpiryField(
    input: ExpiryInput,
    expiry: ExpiryDate?,
    suggested: ExpiryDate?,
    estimateHint: String?,
    onChange: (ExpiryInput) -> Unit,
    onScanDate: () -> Unit,
    dateType: DateType?,
    onDateTypeChange: (DateType?) -> Unit,
    modifier: Modifier = Modifier,
    printedNote: String? = null,
) {
    val pickDate = rememberDatePick(expiry?.date) { onChange(ExpiryInput.Printed(it)) }
    val supporting = when {
        expiry?.source == ExpirySource.ESTIMATED ->
            stringResource(R.string.expiry_help_estimated, estimateHint ?: stringResource(R.string.expiry_estimate_plain))
        expiry?.source == ExpirySource.CHOSEN -> stringResource(R.string.expiry_help_chosen)
        expiry != null -> printedNote ?: stringResource(R.string.expiry_help_printed)
        input == ExpiryInput.None -> stringResource(R.string.expiry_help_none)
        else -> stringResource(R.string.expiry_help_no_estimate)
    }
    Column(modifier) {
        PickerField(
            label = stringResource(R.string.field_expiry_date),
            value = when {
                expiry == null -> stringResource(R.string.no_expiry_date)
                expiry.source == ExpirySource.ESTIMATED -> stringResource(R.string.expiry_estimated, dateText(expiry.date))
                else -> dateText(expiry.date)
            },
            onClick = pickDate,
            tag = "field_expiry",
            icon = R.drawable.ic_calendar,
            supportingText = supporting,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onScanDate, Modifier.testTag("expiry_scan")) {
                ButtonLabel(R.drawable.ic_camera, stringResource(R.string.action_scan_date))
            }
            if (expiry != null) {
                TextButton(onClick = { onChange(ExpiryInput.None) }, Modifier.testTag("expiry_none")) {
                    Text(stringResource(R.string.no_expiry_date))
                }
            }
            if (input != ExpiryInput.Suggested && suggested != null) {
                TextButton(onClick = { onChange(ExpiryInput.Suggested) }, Modifier.testTag("expiry_suggested")) {
                    Text(stringResource(R.string.expiry_use_estimate))
                }
            }
        }
        if (expiry?.source == ExpirySource.PRINTED) {
            val options = listOf(DateType.USE_BY, DateType.BEST_BEFORE, null)
            Column(Modifier.padding(top = 4.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Screen readers hear the label, and then each button as one of three choices.
                Text(
                    stringResource(R.string.date_type_label),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
                )
                SegmentedChoices(
                    options = options,
                    selected = dateType,
                    optionLabel = { stringResource(dateTypeLabel(it)) },
                    optionTag = { option -> "date_type_${option?.key ?: "unknown"}" },
                    onSelect = onDateTypeChange,
                    tag = "field_date_type",
                )
            }
        }
    }
}

/**
 * The opened date of a batch in the edit form (ADR 0013 in the cvkefridge repository). The field shows the date, or
 * "Not opened". A tap opens the date picker, which does not go past today. "Not opened" below the field removes the
 * date. The text below the field says where the estimate after opening comes from, or that the app has none.
 *
 * @param openedDate The opened date of the form, or null.
 * @param estimateHint Where the estimate after opening comes from, or null when the table of foods has no opened days
 *   for the food in the storage area of the form.
 * @param today The last date that the person can select.
 */
@Composable
fun OpenedDateField(
    openedDate: CalendarDate?,
    estimateHint: String?,
    today: CalendarDate,
    onChange: (CalendarDate?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pickDate = rememberDatePick(openedDate, today, onChange)
    Column(modifier) {
        PickerField(
            label = stringResource(R.string.field_opened_date),
            value = openedDate?.let { dateText(it) } ?: stringResource(R.string.opened_date_none),
            onClick = pickDate,
            tag = "field_opened_date",
            icon = R.drawable.ic_calendar,
            supportingText = when {
                openedDate == null -> stringResource(R.string.opened_help_none)
                else -> estimateHint ?: stringResource(R.string.opened_help_no_estimate)
            },
        )
        if (openedDate != null) {
            TextButton(onClick = { onChange(null) }, Modifier.testTag("opened_none")) {
                Text(stringResource(R.string.opened_date_none))
            }
        }
    }
}

@Composable
internal fun rememberDatePick(
    initial: CalendarDate?,
    latest: CalendarDate? = null,
    onConfirm: (CalendarDate) -> Unit,
): () -> Unit {
    var open by rememberSaveable { mutableStateOf(false) }
    if (open) {
        DateDialog(initial, onConfirm = {
            open = false
            onConfirm(it)
        }, onDismiss = { open = false }, latest = latest)
    }
    return { open = true }
}

/**
 * The Material date picker in a dialog. The person can select a day in the calendar, or type the date. On a screen
 * that is not high, for example a phone on its side, the dialog starts with the text field.
 *
 * @param initial The date that is selected at the start, or null for none. The dialog never selects today by itself.
 * @param latest The last date that the person can select, or null for no limit.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateDialog(initial: CalendarDate?, onConfirm: (CalendarDate) -> Unit, onDismiss: () -> Unit, latest: CalendarDate? = null) {
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val limit = latest?.let(::utcMillis)
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial?.let(::utcMillis),
        yearRange = 2000..2100,
        initialDisplayMode = if (height < 600.dp) DisplayMode.Input else DisplayMode.Picker,
        selectableDates = remember(limit) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = limit == null || utcTimeMillis <= limit
            }
        },
    )
    val selected = state.selectedDateMillis?.let { CalendarDate.ofInstant(it, 0) }
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { selected?.let(onConfirm) }, Modifier.testTag("date_confirm"), enabled = selected != null) {
                Text(stringResource(R.string.action_ok))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        DatePicker(state)
    }
}

/** The instant of the start of the date in UTC. The Material date picker uses this value for a date. */
private fun utcMillis(date: CalendarDate): Long = date.toLocalDate().toEpochDay() * 86_400_000L

private val dateFormatters = ConcurrentHashMap<Pair<Locale, FormatStyle>, DateTimeFormatter>()

/** A date in the medium format of the locale, for example "18 Nov 2026". */
@Composable
fun dateText(date: CalendarDate): String = dateText(date.toLocalDate())

/** A date in the full format of the locale, with the day of the week. */
@Composable
fun longDateText(date: CalendarDate): String = dateText(date.toLocalDate(), FormatStyle.FULL)

private fun CalendarDate.toLocalDate(): LocalDate = LocalDate.of(year, month, day)

@Composable
internal fun dateText(date: LocalDate, style: FormatStyle = FormatStyle.MEDIUM): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(date, locale, style) {
        val formatter = dateFormatters.computeIfAbsent(locale to style) { (language, format) ->
            DateTimeFormatter.ofLocalizedDate(format).withLocale(language)
        }
        formatter.format(date)
    }
}

/** Where the estimate comes from, or null when the food has no estimate for the storage kind. */
@Composable
fun estimateHint(food: Food?, kind: StorageKind?, opened: Boolean = false): String? {
    if (food == null || kind == null) return null
    val days = (if (opened) food.openedDays else food.days)[kind] ?: return null
    val label = if (opened) R.plurals.opened_estimate_hint else R.plurals.expiry_estimate_hint
    val name = food.subtitle?.let { stringResource(R.string.food_with_subtitle, food.name, it) } ?: food.name
    return pluralStringResource(label, days, name, stringResource(kind.label()), days)
}

/** A write of a form failed: what failed and what to do, above the buttons. Screen readers hear it when it comes. */
@Composable
fun SaveFailedNote(reason: RejectionReason?, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Card(
        modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.testTag("save_failed"),
        colors = CardDefaults.cardColors(scheme.errorContainer, scheme.onErrorContainer),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_alert), contentDescription = null, Modifier.size(24.dp))
            Text(stringResource(reason?.message() ?: R.string.save_failed_form), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

internal inline fun <reified T> jsonSaver(): Saver<T, String> = Saver(
    save = { Json.encodeToString(it) },
    restore = { Json.decodeFromString<T>(it) },
)
