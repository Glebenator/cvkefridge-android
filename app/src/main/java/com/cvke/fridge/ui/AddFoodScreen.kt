// Add a batch from a name or package and open the receipt scanner from an empty form.
package com.cvke.fridge.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cvke.fridge.R
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.MeasureUnit
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.inventory.AddAgain
import com.cvke.fridge.inventory.AddFoodForm
import com.cvke.fridge.inventory.DateKind
import com.cvke.fridge.inventory.ExpiryChoice
import com.cvke.fridge.inventory.ExpiryInput
import com.cvke.fridge.inventory.FoodSearch
import com.cvke.fridge.inventory.FoodSuggestions
import com.cvke.fridge.inventory.QuantityText
import com.cvke.fridge.inventory.Suggestion
import com.cvke.fridge.inventory.TypedQuantity
import com.cvke.fridge.lookup.ScanSource
import com.cvke.fridge.lookup.Scanned
import com.cvke.fridge.photo.PreparedPhoto
import com.cvke.fridge.photo.ProductPhoto
import com.cvke.fridge.ui.theme.BrandSpinner
import java.text.DecimalFormatSymbols
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

internal const val NAME_DELAY_MS = 60L
private const val MAX_SAVED_CHOICES = 6

@Composable
fun AddFoodScreen(
    viewModel: FridgeViewModel,
    contracts: PhotoContracts,
    screen: Screen.AddFood,
    manualRequests: Int,
    snackbar: SnackbarHostState,
    onManageAreas: () -> Unit,
    onScanDate: (token: String) -> Unit,
    onScan: (String?) -> Unit,
    onScanReceipt: () -> Unit,
    onClose: () -> Unit,
    onSaved: (scanNext: Boolean) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val photos by viewModel.photos.collectAsStateWithLifecycle()
    val formPhotos by viewModel.formPhotos.collectAsStateWithLifecycle()
    val recentHidden by viewModel.recentHidden.collectAsStateWithLifecycle()
    val ready = state as? FridgeUiState.Ready
    if (ready == null || (ready.stock == null && screen.productId != null)) {
        SubScreen(stringResource(R.string.add_food), onClose, snackbar, "add_food_screen", close = true) { NotReady(state, viewModel::load, it) }
        return
    }
    val stock = ready.stock
    val products = stock?.products ?: remember { FoodSuggestions.Products(emptyList()) }
    val inStock = stock?.batches?.active.orEmpty()
    val areas = ready.inventory.storageAreas
    val scan = screen.scan
    val locale = LocalConfiguration.current.locales[0]
    val separator = remember(locale) { DecimalFormatSymbols.getInstance(locale).decimalSeparator }
    var form by rememberSaveable(stateSaver = jsonSaver<AddFoodForm>()) {
        val area = AddFoodForm.startArea(ready.lastAreaId, screen.openAreaId, areas)
        val existing = screen.productId?.let(products::get)
        val initial = when {
            existing != null -> {
                val values = checkNotNull(stock).batches.values(existing.id, forScan = scan != null)
                AddFoodForm.again(existing, values, area, separator, scan)
            }
            scan != null -> AddFoodForm.scanned(scan, area, separator).withUsualArea(ready.foods, areas)
            else -> AddFoodForm(storageAreaId = area, selectedProductId = screen.productId)
        }
        mutableStateOf(if (screen.openAreaId == area) initial.withArea(area) else initial)
    }
    var revision by remember { mutableLongStateOf(0) }
    var results by remember(stock) { mutableStateOf<FoodSearch?>(null) }
    var queuedSave by rememberSaveable { mutableStateOf<Boolean?>(null) }

    fun changeName(next: AddFoodForm) {
        revision++
        queuedSave = null
        if (next.name.isBlank() || next.foodChosen) results = null
        val reset = !form.keepUnit && form.pendingName == null && form.product(products) != null && next.product(products) == null
        form = if (reset) next.copy(quantity = AddFoodForm.DEFAULT_QUANTITY, unit = MeasureUnit.PCS) else next
    }

    var draft by rememberSaveable { mutableIntStateOf(0) }
    var another by rememberSaveable { mutableStateOf(false) }

    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val amountFocus = remember { FocusRequester() }
    val nameFocus = remember { FocusRequester() }
    var nameFocused by remember { mutableStateOf(false) }
    fun saved() {
        when {
            scan != null -> onSaved(another)
            another -> {
                draft++
                changeName(form.next().copy(areaKept = screen.openAreaId == form.storageAreaId))
                photo = null
                nameFocus.requestFocus()
            }
            else -> onSaved(false)
        }
    }
    val (token, saving, failed) = rememberFormSubmission(viewModel, ::saved, draft)
    val makingPhoto = formPhotos[token] == FormPhoto.Making
    LaunchedEffect(formPhotos[token]) {
        val made = formPhotos[token] as? FormPhoto.Ready ?: return@LaunchedEffect
        photo?.let { viewModel.discardFormPhoto(PreparedPhoto(it)) }
        photo = made.photo.path
        viewModel.formPhotoRead(token)
    }
    ScannedDateEffect(viewModel, token) { form = form.withScannedDate(it) }
    val sources = rememberPhotoSources(contracts, viewModel::newCameraCapture) { viewModel.makeFormPhoto(token, it) }

    var lastRequest by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(manualRequests) {
        val focusName = lastRequest?.let { it != manualRequests } ?: (screen.byHand || scan != null)
        if (focusName && form.name.isEmpty()) nameFocus.requestFocus()
        lastRequest = manualRequests
    }

    val matching = form.pendingName != null
    val existing = if (matching) null else form.product(products)
    val conflict = if (matching) null else form.barcodeConflict(products, existing)
    val separateName = if (!matching && conflict == null) form.separateName(products, ready.foods, existing) else null

    val matches = remember(products, ready.foods, form.name, form.choices, separateName, scan) {
        if (scan == null && separateName != null) form.savedChoices(products, ready.foods, MAX_SAVED_CHOICES + 1)
        else emptyList()
    }
    val offers = matches.take(MAX_SAVED_CHOICES)
    var savingSeparate by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val photoField = existing == null || photos[existing.id] == null
    val canSave = !saving && !makingPhoto && queuedSave == null
    fun save(addAnother: Boolean, approvedName: String? = null) {
        if (saving || makingPhoto || queuedSave != null || viewModel.formWrite.value.blocksSave(token)) return
        val current = viewModel.state.value as? FridgeUiState.Ready
        if (form.pendingName != null || stock == null || current?.stock !== stock) {
            queuedSave = addAnother
            return
        }
        val action = form.action(products, current.inventory.storageAreas, current.foods, current.today)
        if (action == null) {
            form = form.copy(checked = true)
            when {
                form.nameError() != null || form.barcodeConflict(products) != null -> nameFocus.requestFocus()
                form.quantityError() != null -> amountFocus.requestFocus()
            }
        } else if (scan == null && action.productId == null && products.named(form.name) != null && action.name != approvedName) {
            focus.clearFocus()
            savingSeparate = addAnother
        } else {
            focus.clearFocus()
            another = addAnother
            val usePhoto = action.productId == null || photos[action.productId] == null
            viewModel.perform(action, token, photo?.takeIf { usePhoto }?.let(::PreparedPhoto))
        }
    }

    savingSeparate?.let { addAnother ->
        if (separateName != null) {
            AlertDialog(
                onDismissRequest = { savingSeparate = null },
                title = { Text(stringResource(R.string.food_keep_separate)) },
                text = { Text(stringResource(R.string.food_confirm_separate, separateName)) },
                confirmButton = {
                    TextButton({
                        savingSeparate = null
                        save(addAnother, separateName)
                    }, Modifier.testTag("save_separate")) { Text(stringResource(R.string.food_save_separate)) }
                },
                dismissButton = {
                    TextButton({ savingSeparate = null }, Modifier.testTag("review_choices")) {
                        Text(stringResource(R.string.food_check_matches))
                    }
                },
            )
        } else LaunchedEffect(Unit) { savingSeparate = null }
    }

    val edit = revision
    val focused = nameFocused
    val request = queuedSave
    LaunchedEffect(edit, stock, focused, request, saving) {
        if (stock == null || saving) return@LaunchedEffect
        val snapshot = form
        val suggest = focused && request == null && snapshot.name.isNotBlank()
        if (snapshot.pendingName != null || suggest) {
            if (suggest && snapshot.pendingName != null) delay(NAME_DELAY_MS)
            val found = withContext(Dispatchers.Default) {
                FoodSearch.run(edit, snapshot, products, ready.foods, areas, suggest) { ensureActive() }
            }
            if (!found.appliesTo(revision, form) || (viewModel.state.value as? FridgeUiState.Ready)?.stock !== stock) {
                return@LaunchedEffect
            }
            val resolved = found.applyTo(revision, form, ready.foods, areas)
            val saved = if (snapshot.pendingName != null && scan == null && !resolved.keepUnit) resolved.product(products) else null
            form = if (saved == null) resolved else {
                resolved.again(stock.batches.values(saved.id).copy(storageAreaId = null), separator)
            }
            results = found
        }
        if (request != null && queuedSave == request && edit == revision) {
            queuedSave = null
            save(request)
        }
    }

    val area = areas.firstOrNull { it.id == form.storageAreaId }
    val suggested = form.estimate(areas, ready.foods, ready.today)
    val nameError = when {
        conflict != null -> stringResource(R.string.error_barcode_owner, conflict.name)
        form.selectedProductId != null && existing == null -> stringResource(R.string.notice_stock_changed)
        form.checked -> form.nameError()?.let { stringResource(it.foodMessage()) }
        else -> null
    }

    val scheme = MaterialTheme.colorScheme
    val fieldColors = TextFieldDefaults.colors(
        unfocusedIndicatorColor = Color.Transparent,
        focusedIndicatorColor = Color.Transparent,
        errorIndicatorColor = Color.Transparent,
        errorContainerColor = scheme.errorContainer,
        unfocusedContainerColor = scheme.surfaceContainer,
        focusedContainerColor = scheme.secondaryContainer,
    )
    val canScan = scan == null && (screen.productId == null || draft > 0) && !makingPhoto && !saving
    var confirmScan by rememberSaveable { mutableStateOf(false) }
    fun emptyDraft() = form.copy(checked = false) == form.next().copy(areaKept = screen.openAreaId == form.storageAreaId) && photo == null
    fun requestScan() {
        if (emptyDraft()) onScan(null) else confirmScan = true
    }
    if (confirmScan) {
        AlertDialog(
            onDismissRequest = { confirmScan = false },
            title = { Text(stringResource(R.string.scan_replace_title)) },
            text = { Text(stringResource(R.string.scan_replace_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmScan = false
                        onScan(photo)
                    },
                    modifier = Modifier.testTag("scan_replace"),
                ) { Text(stringResource(R.string.scan_replace)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmScan = false }, modifier = Modifier.testTag("scan_cancel")) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
    val showBanner = canScan && !screen.byHand && form.name.isBlank() && !nameFocused
    SubScreen(
        title = stringResource(R.string.add_food),
        onBack = onClose,
        snackbar = snackbar,
        tag = "add_food_screen",
        close = true,
        bottomBar = {
            FormButtons {
                TextButton(
                    onClick = { save(addAnother = true) },
                    modifier = Modifier.heightIn(min = 52.dp).testTag(if (scan != null) "save_scan_next" else "save_another"),
                    enabled = canSave,
                ) {
                    Text(stringResource(if (scan != null) R.string.action_save_and_scan_next else R.string.action_save_and_add_another))
                }
                Button(
                    onClick = { save(addAnother = false) },
                    modifier = Modifier.widthIn(min = 144.dp).heightIn(min = 52.dp).testTag("save"),
                    enabled = canSave,
                ) {
                    Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.action_save), fontWeight = FontWeight.Bold)
                }
            }
        },
    ) { padding ->
        FormColumn(padding) {
            if (scan != null) ScanNote(scan)

            if (showBanner) {
                ScanCard(::requestScan)
                if (emptyDraft()) {
                    PhotoAction(
                        R.drawable.ic_camera, R.string.receipt_scan, "scan_receipt",
                        onClick = { if (emptyDraft() && !viewModel.formWrite.value.blocksSave(token)) onScanReceipt() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            TextField(
                value = form.name,
                onValueChange = { text ->
                    if (text != form.name) changeName(form.editingName(text))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(nameFocus)
                    .onFocusChanged { nameFocused = it.isFocused }
                    .semantics { if (nameError != null) error(nameError) }
                    .testTag("field_name"),
                shape = MaterialTheme.shapes.large,
                colors = fieldColors,
                leadingIcon = {
                    if (form.name.isBlank() || nameFocused) {
                        Icon(painterResource(R.drawable.ic_search), null, tint = scheme.primary)
                    } else {
                        FoodArt(form.name, existing?.category ?: form.category, Modifier.padding(start = 10.dp), size = 40.dp)
                    }
                },
                trailingIcon = if (canScan && !showBanner) ({
                    IconButton(::requestScan, Modifier.testTag("name_scan")) {
                        Icon(painterResource(R.drawable.ic_barcode_scan), stringResource(R.string.action_scan_barcode), tint = scheme.primary)
                    }
                }) else null,
                label = {
                    Text(stringResource(if (form.name.isBlank() && !nameFocused) R.string.add_name_prompt else R.string.field_name))
                },
                textStyle = MaterialTheme.typography.titleMedium,
                supportingText = when {
                    nameError != null -> ({ Text(nameError, Modifier.testTag("error_name")) })
                    separateName != null && offers.isEmpty() -> ({
                        Text(stringResource(R.string.add_food_separate, separateName), Modifier.testTag("name_separate"))
                    })
                    existing != null -> ({
                        Text(
                            stringResource(if (existing.id in inStock) R.string.add_food_existing else R.string.add_food_again),
                            Modifier.testTag("name_existing"),
                        )
                    })
                    else -> null
                },
                isError = nameError != null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { amountFocus.requestFocus() }),
                singleLine = true,
            )

            val shown = results
            val choiceIds = if (matching && focused) shown?.choices.orEmpty() else form.choices
            val forms = remember(choiceIds, ready.foods, offers) {
                choiceIds.filterNot { id -> offers.any { it.foodId == id } }.mapNotNull(ready.foods::food)
            }
            val formsView = remember { BringIntoViewRequester() }
            fun currentEdit() = edit == revision && queuedSave == null &&
                (viewModel.state.value as? FridgeUiState.Ready)?.stock === stock
            val offerView = remember { BringIntoViewRequester() }
            if (offers.isNotEmpty()) {
                Column(Modifier.bringIntoViewRequester(offerView), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (product in offers) {
                        val description = if (matches.size > 1) {
                            product.foodId?.let(ready.foods::food)?.shortLabel() ?: stringResource(product.category.label())
                        } else null
                        val purchases = checkNotNull(stock).batches.values(product.id)
                        val switch = if (form.keepUnit && form.unit != product.unit) {
                            val next = form.chooseSaved(product, purchases, ready.foods, areas, separator)
                            (QuantityText.parse(next.quantity) as? TypedQuantity.Value)?.let { quantityText(it.thousandths, product.unit) }
                        } else null
                        SavedFoodOffer(product, ready.content, canSave, product.id in inStock, description, switch) {
                            if (currentEdit() && canSave && form.pendingName == null) {
                                focus.clearFocus()
                                changeName(form.chooseSaved(product, purchases, ready.foods, areas, separator))
                            }
                        }
                    }
                }
            }
            if (matches.size > MAX_SAVED_CHOICES) {
                Text(stringResource(R.string.food_more_matches), style = MaterialTheme.typography.bodyMedium)
            }
            if (forms.isNotEmpty()) {
                FoodForms(
                    forms, form.foodId, !matching && canSave, Modifier.bringIntoViewRequester(formsView),
                    other = offers.isNotEmpty(),
                    showMissingDate = !matching && form.foodId == null && form.expiry == ExpiryInput.Suggested,
                ) { food ->
                    if (currentEdit() && form.pendingName == null && food.id in form.choices) {
                        focus.clearFocus()
                        changeName(form.withChoice(food, ready.foods, areas))
                    }
                }
            }

            val recent = scan == null && form.name.isBlank()
            val suggestions = when {
                !focused || stock == null -> emptyList()
                recent -> remember(ready.recent, recentHidden) { AddAgain.shown(ready.recent, recentHidden).map(Suggestion::OfProduct) }
                else -> shown?.suggestions.orEmpty().filterNot { it is Suggestion.OfProduct && it.product in offers }
            }
            val suggestionsView = remember { BringIntoViewRequester() }
            val target by rememberUpdatedState(
                when {
                    offers.isNotEmpty() -> offerView
                    forms.isNotEmpty() -> formsView
                    suggestions.isNotEmpty() -> suggestionsView
                    else -> null
                },
            )
            LaunchedEffect(focused) {
                if (focused) snapshotFlow { target }.filterNotNull().first().bringIntoView()
            }
            if (suggestions.isNotEmpty()) {
                val enabled = canSave && (recent || shown?.canSelect(edit, form) == true)
                Suggestions(
                    suggestions,
                    enabled = enabled,
                    modifier = Modifier.bringIntoViewRequester(suggestionsView),
                    inStock = inStock,
                    title = if (recent) stringResource(R.string.suggestions_recent) else null,
                    onRemove = if (recent) { id -> if (currentEdit() && form.name.isBlank()) viewModel.hideRecent(id) } else null,
                    onSelect = { suggestion ->
                        if (!currentEdit() || !enabled || (!recent && shown !== results)) return@Suggestions
                        focus.clearFocus()
                        val product = (suggestion as? Suggestion.OfProduct)?.product
                        if (product != null && scan == null) {
                            changeName(form.chooseSaved(product, checkNotNull(stock).batches.values(product.id), ready.foods, areas, separator))
                        } else {
                            val selected = form.selecting(suggestion, ready.foods, areas)
                            val linked = product?.let { selected.copy(selectedProductId = it.id) }
                            changeName(if (linked != null && linked.product(products) == product) linked else selected)
                        }
                    },
                )
            }

            val storage = @Composable { item: Modifier ->
                StorageAreaField(
                    areas = ready.content.areas,
                    selectedId = form.storageAreaId,
                    onSelect = { form = form.withArea(it) },
                    onManageAreas = onManageAreas,
                    error = form.checked && area == null,
                    modifier = item,
                )
            }
            val amount = @Composable { item: Modifier ->
                AmountField(
                    value = form.quantity,
                    onChange = {
                        val shownUnit = if (existing != null && !form.keepUnit) existing.unit else form.unit
                        form = form.copy(quantity = it, unit = shownUnit, quantityEdited = true)
                    },
                    problem = form.quantityError()?.takeIf { form.checked },
                    separator = separator,
                    focus = amountFocus,
                    modifier = item,
                    unit = existing?.let { stringResource(unitName(if (form.keepUnit) form.unit else it.unit)) },
                )
            }
            if (existing == null) {
                ResponsivePair(
                    first = { item ->
                        CategoryField(
                            category = form.category,
                            onSelect = { form = form.copy(category = it, categoryChosen = true) },
                            modifier = item,
                        )
                    },
                    second = storage,
                )
                ResponsivePair(
                    firstWeight = 1.44f,
                    first = amount,
                    second = { item ->
                        UnitField(form.unit, onSelect = { form = form.copy(unit = it, unitSpecified = true) }, modifier = item)
                    },
                )
            } else {
                storage(Modifier.fillMaxWidth())
                val previousId = stock?.batches?.values(existing.id)?.storageAreaId
                val previous = ready.content.areas.firstOrNull { it.id == previousId }
                val usualKind = form.hintKind ?: form.food(ready.foods)?.usualKind
                if (previous != null && form.storageAreaId == previous.id && previous.kind != StorageKind.FRIDGE &&
                    (usualKind == null || usualKind == StorageKind.FRIDGE)
                ) {
                    val fridge = ready.content.areas.firstOrNull { it.id == StorageArea.fridge.id }
                    FlowRow(
                        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.food_last_area, previous.name), style = MaterialTheme.typography.bodyMedium)
                        if (fridge != null) {
                            TextButton(
                                { form = form.withArea(fridge.id) }, Modifier.heightIn(min = 48.dp).testTag("storage_fridge"),
                                enabled = canSave,
                            ) { Text(stringResource(R.string.food_use_fridge, fridge.name)) }
                        }
                    }
                }
                amount(Modifier.fillMaxWidth())
            }
            ExpiryField(
                input = form.expiry,
                expiry = ExpiryChoice.expiry(form.expiry, suggested, form.dateType),
                suggested = suggested,
                estimateHint = estimateHint(form.food(ready.foods), area?.kind),
                onChange = { form = form.withExpiry(it) },
                onScanDate = { onScanDate(token) },
                dateType = form.dateType,
                onDateTypeChange = { form = form.copy(dateType = it) },
                printedNote = barcodeDateNote(scan, form.expiry),
                addingFood = true,
                awaitingName = form.name.isBlank(),
            )
            TextField(
                value = if (form.usesSavedNote) existing?.note.orEmpty() else form.note,
                onValueChange = { form = form.withNote(it) },
                modifier = Modifier.fillMaxWidth().testTag("field_note"),
                label = { Text(stringResource(R.string.field_note)) },
                placeholder = { Text(stringResource(R.string.field_note_placeholder)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                shape = MaterialTheme.shapes.large,
                colors = fieldColors,
                leadingIcon = { Icon(painterResource(R.drawable.ic_edit), null, tint = scheme.primary) },
            )
            if (photoField) {
                FormPhotoField(
                    photo = photo,
                    making = makingPhoto,
                    sources = sources,
                    onRemove = {
                        photo?.let { viewModel.discardFormPhoto(PreparedPhoto(it)) }
                        photo = null
                    },
                )
            }
            if (!matching) form.storageAdvice(existing, ready.foods)?.let { StorageAdviceCard(it) }
            if (failed != null) SaveFailedNote(failed.message)
        }
    }
}

@Composable
private fun FormPhotoField(photo: String?, making: Boolean, sources: PhotoSources, onRemove: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().testTag("form_photo"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (photo != null || making) Text(
            stringResource(R.string.field_photo),
            Modifier.semantics { heading() },
            color = scheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
        )
        when {
            making -> Row(
                Modifier.heightIn(min = 48.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.testTag("form_photo_making"),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrandSpinner()
                Text(stringResource(R.string.photo_adding), color = scheme.onSurface, style = MaterialTheme.typography.bodyLarge)
            }
            photo != null -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                ProductPhotoImage(
                    ProductPhoto(photo),
                    MaterialTheme.shapes.medium,
                    scheme.surfaceContainerHigh,
                    Modifier.size(96.dp).testTag("form_photo_image"),
                )
                Column {
                    ChangePhotoButton(sources)
                    PhotoButton(R.drawable.ic_image_remove, R.string.photo_remove, "form_photo_remove", onRemove)
                }
            }
            !sources.canTake -> PhotoAction(
                R.drawable.ic_image_plus, R.string.photo_choose, "photo_choose", sources.choose, Modifier.fillMaxWidth(),
            )
            else -> ResponsivePair(
                first = { item ->
                    PhotoAction(R.drawable.ic_camera, R.string.photo_take, "photo_take", sources.take, item)
                },
                second = { item ->
                    PhotoAction(R.drawable.ic_image_plus, R.string.photo_choose, "photo_choose", sources.choose, item)
                },
            )
        }
    }
}

@Composable
private fun Food.shortLabel(): String = when (id) {
    "fk-3" -> stringResource(R.string.food_form_block)
    "fk-5" -> stringResource(R.string.food_form_shredded)
    else -> subtitle?.replaceFirstChar { it.titlecase() } ?: name
}

@Composable
internal fun FoodForms(
    foods: List<Food>,
    selected: String?,
    enabled: Boolean,
    modifier: Modifier,
    other: Boolean = false,
    showMissingDate: Boolean = false,
    onSelect: (Food) -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(if (other) R.string.food_form_other else R.string.food_form_prompt),
            modifier = Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            },
            style = MaterialTheme.typography.titleSmall,
        )
        val sameName = foods.all { it.name == foods.first().name }
        FlowRow(
            Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (food in foods) {
                val chosen = food.id == selected
                val fullName = food.subtitle?.let { stringResource(R.string.food_with_subtitle, food.name, it) } ?: food.name
                val label = if (sameName) food.shortLabel() else fullName
                FilterChip(
                    selected = chosen,
                    enabled = enabled,
                    onClick = { onSelect(food) },
                    label = { Text(label, Modifier.padding(vertical = 6.dp)) },
                    leadingIcon = if (chosen) ({ Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp)) }) else null,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("food_form_${food.id}")
                        .semantics { if (label != fullName) contentDescription = fullName },
                )
            }
        }
        if (showMissingDate) {
            Text(
                stringResource(R.string.food_form_no_date), Modifier.testTag("form_no_date"),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Suggestions(
    suggestions: List<Suggestion>,
    enabled: Boolean,
    inStock: Set<String>,
    title: String?,
    onSelect: (Suggestion) -> Unit,
    modifier: Modifier = Modifier,
    onRemove: ((productId: String) -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth().testTag("suggestions"), shape = MaterialTheme.shapes.large, color = scheme.surfaceContainerLow) {
        Column {
            if (title != null) {
                Text(
                    title,
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).semantics { heading() },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            suggestions.forEachIndexed { index, suggestion ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = 66.dp), color = scheme.outlineVariant)
                val (name, detail, tag) = when (suggestion) {
                    is Suggestion.OfProduct -> Triple(
                        suggestion.product.name,
                        stringResource(if (suggestion.product.id in inStock) R.string.suggestion_in_inventory else R.string.suggestion_had_before),
                        "suggestion_product_${suggestion.product.id}",
                    )
                    is Suggestion.OfFood -> Triple(suggestion.food.name, suggestion.food.subtitle, "suggestion_food_${suggestion.food.id}")
                }
                val alias = (suggestion as? Suggestion.OfFood)?.alias
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                val headline = remember(name, alias, muted) {
                    buildAnnotatedString {
                        append(name)
                        if (alias != null) {
                            withStyle(SpanStyle(color = muted)) { append(" · " + alias.replaceFirstChar { it.titlecase() }) }
                        }
                    }
                }
                val category = when (suggestion) {
                    is Suggestion.OfProduct -> suggestion.product.category
                    is Suggestion.OfFood -> suggestion.food.category
                }
                ListItem(
                    leadingContent = {
                        FoodArt(name, category, size = 38.dp)
                    },
                    headlineContent = { Text(headline, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.clickable(enabled = enabled) { onSelect(suggestion) }.testTag(tag),
                    supportingContent = detail?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
                    trailingContent = (suggestion as? Suggestion.OfProduct)?.product?.takeIf { onRemove != null }?.let { product ->
                        {
                            IconButton({ onRemove?.invoke(product.id) }, enabled = enabled, modifier = Modifier.testTag("recent_remove_${product.id}")) {
                                Icon(
                                    painterResource(R.drawable.ic_close),
                                    contentDescription = stringResource(R.string.recent_remove, product.name),
                                )
                            }
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }
}

@Composable
private fun ScanNote(scan: Scanned, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val text = when (scan.source) {
        ScanSource.FOUND -> R.string.scan_from_open_food_facts
        ScanSource.NOT_FOUND -> R.string.scan_not_found
        ScanSource.NOT_LOOKED_UP -> R.string.scan_not_looked_up
        ScanSource.LOOKUP_PAUSED -> R.string.scan_lookup_paused
        ScanSource.IN_INVENTORY -> return
    }
    Card(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.testTag("scan_note")) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(R.drawable.ic_barcode_scan), contentDescription = null, tint = scheme.primary)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(text), color = scheme.onSurface, style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.scan_barcode, scan.barcode),
                    color = scheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun barcodeDateNote(scan: Scanned?, expiry: ExpiryInput): String? {
    val fromBarcode = AddFoodForm.scannedExpiry(scan)
    if (fromBarcode !is ExpiryInput.Printed || expiry != fromBarcode) return null
    return when (val kind = scan?.printedDateKind?.takeIf { it != DateKind.UNKNOWN }) {
        null -> stringResource(R.string.expiry_help_barcode)
        else -> stringResource(R.string.expiry_help_barcode_kind, stringResource(kind.label()))
    }
}

@androidx.annotation.StringRes
fun DateKind.label(): Int = when (this) {
    DateKind.USE_BY -> R.string.date_kind_use_by
    DateKind.BEST_BEFORE -> R.string.date_kind_best_before
    DateKind.EXPIRATION, DateKind.UNKNOWN -> R.string.date_kind_expiration
}
