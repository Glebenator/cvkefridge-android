package com.cvke.fridge.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.cvke.fridge.inventory.AddAgain
import com.cvke.fridge.inventory.AddFoodForm
import com.cvke.fridge.inventory.DateKind
import com.cvke.fridge.inventory.ExpiryChoice
import com.cvke.fridge.inventory.ExpiryInput
import com.cvke.fridge.inventory.Suggestion
import com.cvke.fridge.lookup.ScanSource
import com.cvke.fridge.lookup.Scanned
import com.cvke.fridge.photo.PreparedPhoto
import com.cvke.fridge.photo.ProductPhoto
import com.cvke.fridge.ui.theme.BrandSpinner
import java.text.DecimalFormatSymbols

/**
 * The form that adds food by hand: the name, the category, the quantity and the unit, the storage area, and the
 * expiry date. The form is one short screen (`docs/research/competitor-apps.md` in the cvkefridge repository,
 * section 8.3). The name field suggests the foods of the table of foods and the products in the inventory. A name of
 * a product in the inventory adds a batch to that product. The expiry date starts as the estimated date for the food
 * and the storage area, and it is never today by default. "Save and add another" keeps the form open, with the
 * storage area. An empty name field suggests the foods that the person had before and has none of now, and such a
 * food gets the storage area of its newest batch and its usual quantity.
 *
 * "Add again" and "Add a batch" open the form with the name of the product, the storage area
 * of its newest batch, its usual quantity, and the estimated date from today. A date of an earlier batch is never in
 * the form.
 *
 * After a scan ([Screen.AddFood.scan]), the form opens with the values of the product lookup: the name, the category,
 * the food of the table of foods, and the quantity of the package. The form says where the values come from. The
 * expiry date is the printed date of a GS1 2D barcode, and the field says that it came from the barcode; with no such
 * date, the field shows that the date is an estimate. Everything stays editable. "Scan date" below the expiry date
 * opens the date scanner ([DateScanScreen]), and the date that the person accepts there becomes the printed date. A
 * printed date has its date type below it ("Use by", "Best before", or "Not known"). The barcode and the date scanner
 * fill it in when they give it. When Open Food Facts does not have the
 * barcode, the name is empty and has the focus, and the barcode stays. "Save and scan next" saves and shows the
 * scanner again. The name field of an empty form has a button that opens the scanner.
 *
 * The form can give the food a photo: "Take a photo" opens the camera app, and "Choose a photo" opens the photo picker
 * (see [rememberPhotoSources]). The field is at the end of the form, because the photo is optional. It is there for a
 * new food, and for a food in the inventory with no photo. The app makes the photo at once, and the product gets it
 * after the save.
 *
 * A write that fails leaves the form as it is, with a message above the buttons.
 *
 * @param onSaved The changes are in the change log. It gets true for "Save and scan next".
 */
@Composable
fun AddFoodScreen(
    viewModel: FridgeViewModel,
    contracts: PhotoContracts,
    screen: Screen.AddFood,
    snackbar: SnackbarHostState,
    onManageAreas: () -> Unit,
    onScanDate: (token: String) -> Unit,
    onScan: (String?) -> Unit,
    onClose: () -> Unit,
    onSaved: (scanNext: Boolean) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val photos by viewModel.photos.collectAsStateWithLifecycle()
    val formPhotos by viewModel.formPhotos.collectAsStateWithLifecycle()
    val recentHidden by viewModel.recentHidden.collectAsStateWithLifecycle()
    val ready = state as? FridgeUiState.Ready
    if (ready == null) {
        SubScreen(stringResource(R.string.add_food), onClose, snackbar, "add_food_screen", close = true) { NotReady(state, viewModel::load, it) }
        return
    }
    val products = ready.inventory.products
    val areas = ready.inventory.storageAreas
    val scan = screen.scan
    val locale = LocalConfiguration.current.locales[0]
    val separator = DecimalFormatSymbols.getInstance(locale).decimalSeparator
    var form by rememberSaveable(stateSaver = jsonSaver<AddFoodForm>()) {
        val area = AddFoodForm.startArea(ready.lastAreaId, screen.openAreaId, areas)
        val existing = products.firstOrNull { it.id == screen.productId }
        val initial = when {
            existing != null -> {
                val values = AddAgain.values(ready.inventory, existing.id, forScan = scan != null)
                val repeat = AddFoodForm.again(existing, values, area, separator)
                if (scan == null) repeat else repeat.copy(
                    barcode = scan.barcode,
                    unitSpecified = true,
                    expiry = AddFoodForm.scannedExpiry(scan),
                    dateType = AddFoodForm.scannedDateType(scan),
                )
            }
            scan != null -> AddFoodForm.scanned(scan, area, separator).withUsualArea(ready.foods, areas)
            else -> AddFoodForm(storageAreaId = area)
        }
        mutableStateOf(if (screen.openAreaId == area) initial.withArea(area) else initial)
    }
    var another by rememberSaveable { mutableStateOf(false) }
    // The path of the photo of the form. It stays when Android stops the app in the background.
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val amountFocus = remember { FocusRequester() }
    val nameFocus = remember { FocusRequester() }
    var nameFocused by remember { mutableStateOf(false) }
    val (token, saving, failed) = rememberFormSubmission(viewModel) {
        when {
            scan != null -> onSaved(another)
            another -> {
                form = form.next().copy(areaKept = screen.openAreaId == form.storageAreaId)
                // The saved food got the photo.
                photo = null
                nameFocus.requestFocus()
            }
            else -> onSaved(false)
        }
    }
    val makingPhoto = formPhotos[token] == FormPhoto.Making
    LaunchedEffect(formPhotos[token]) {
        val made = formPhotos[token] as? FormPhoto.Ready ?: return@LaunchedEffect
        photo?.let { viewModel.discardFormPhoto(PreparedPhoto(it)) }
        photo = made.photo.path
        viewModel.formPhotoRead(token)
    }
    ScannedDateEffect(viewModel, token) { form = form.withScannedDate(it) }
    val sources = rememberPhotoSources(contracts, viewModel::newCameraCapture) { viewModel.makeFormPhoto(token, it) }
    // With no name from the lookup, the person types the name first.
    var focusAsked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!focusAsked && scan != null && form.name.isEmpty()) nameFocus.requestFocus()
        focusAsked = true
    }

    val existing = form.product(products)
    val conflict = form.barcodeConflict(products)
    val separateName = if (conflict == null) form.separateName(products, ready.foods) else null
    // A food in the inventory that has a photo keeps it. The form then has no photo field.
    val photoField = existing == null || photos[existing.id] == null
    fun save(addAnother: Boolean) {
        if (saving || makingPhoto) return
        val action = form.action(products, areas, ready.foods, ready.today)
        if (action == null) {
            form = form.copy(checked = true)
            when {
                form.nameError() != null || conflict != null -> nameFocus.requestFocus()
                form.quantityError() != null -> amountFocus.requestFocus()
            }
        } else {
            another = addAnother
            viewModel.perform(action, token, photo?.takeIf { photoField }?.let(::PreparedPhoto))
        }
    }

    val inStock = remember(ready.inventory) { ready.inventory.activeBatches.mapTo(HashSet()) { it.productId } }
    val area = areas.firstOrNull { it.id == form.storageAreaId }
    val suggested = form.estimate(products, areas, ready.foods, ready.today)
    val nameError = when {
        conflict != null -> stringResource(R.string.error_barcode_owner, conflict.name)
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
    val canScan = scan == null && screen.productId == null && !makingPhoto && !saving
    var confirmScan by rememberSaveable { mutableStateOf(false) }
    fun requestScan() {
        if (form.copy(checked = false) == form.next().copy(areaKept = screen.openAreaId == form.storageAreaId) && photo == null) onScan(null) else confirmScan = true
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
    val showBanner = canScan && form.name.isBlank() && !nameFocused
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
                    enabled = !saving && !makingPhoto,
                ) {
                    Text(stringResource(if (scan != null) R.string.action_save_and_scan_next else R.string.action_save_and_add_another))
                }
                Button(
                    onClick = { save(addAnother = false) },
                    modifier = Modifier.widthIn(min = 144.dp).heightIn(min = 52.dp).testTag("save"),
                    enabled = !saving && !makingPhoto,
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
            // A new food can come from a barcode. The card is first in the form, so the scanner is one tap away.
            if (showBanner) ScanCard(::requestScan)
            TextField(
                value = form.name,
                onValueChange = { form = form.withName(it, ready.foods, areas) },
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
                    separateName != null -> ({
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
                singleLine = true,
            )
            // An empty name field shows the foods that the person added, used, or threw away last. A form after a scan
            // has its own name, so it does not show them.
            val recent = scan == null && form.name.isBlank()
            val suggestions = remember(form.name, form.foodId, products, ready.foods, ready.recent, recentHidden, recent) {
                if (recent) {
                    AddAgain.shown(ready.recent, recentHidden).map(Suggestion::OfProduct)
                } else {
                    form.suggestions(products, ready.foods)
                }
            }
            val showSuggestions = nameFocused && suggestions.isNotEmpty()
            // On a small screen with the keyboard open, the suggestions can be below the visible part of the form.
            val suggestionsView = remember { BringIntoViewRequester() }
            LaunchedEffect(showSuggestions, suggestions) {
                if (showSuggestions) suggestionsView.bringIntoView()
            }
            if (showSuggestions) {
                Suggestions(
                    suggestions,
                    modifier = Modifier.bringIntoViewRequester(suggestionsView),
                    inStock = inStock,
                    title = if (recent) stringResource(R.string.suggestions_recent) else null,
                    onRemove = if (recent) viewModel::hideRecent else null,
                    onSelect = { suggestion ->
                        focus.clearFocus()
                        val selected = form.withSuggestion(suggestion, ready.foods, areas)
                        // A product that the person had before, and each recent food, gets its storage area and its
                        // usual quantity.
                        val product = (suggestion as? Suggestion.OfProduct)?.product?.takeIf { recent || it.id !in inStock }
                        form = if (product == null || scan != null || selected.product(products) != product) {
                            selected
                        } else {
                            selected.again(AddAgain.values(ready.inventory, product.id), separator)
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
                amount(Modifier.fillMaxWidth())
            }
            ExpiryField(
                input = form.expiry,
                expiry = ExpiryChoice.expiry(form.expiry, suggested, form.dateType),
                suggested = suggested,
                estimateHint = estimateHint(form.food(products, ready.foods), area?.kind),
                onChange = { form = form.withExpiry(it) },
                onScanDate = { onScanDate(token) },
                dateType = form.dateType,
                onDateTypeChange = { form = form.copy(dateType = it) },
                printedNote = barcodeDateNote(scan, form.expiry),
                addingFood = true,
                awaitingName = form.name.isBlank(),
            )
            TextField(
                value = form.note,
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
            form.storageAdvice(products, ready.foods)?.let { StorageAdviceCard(it) }
            if (failed != null) SaveFailedNote(failed.reason)
        }
    }
}

/**
 * The photo of the add form: "Take a photo" and "Choose a photo", or the photo with "Change photo" and "Remove". While
 * the app makes the photo, the field says so, and screen readers hear it.
 */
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

/**
 * The suggestions below the name field. A product in the inventory says so, and a product that the person had before
 * says that also. A food of the table shows the text that tells it from the other foods with the same name. A food
 * that agrees with the text by an alias shows that alias after its name, in a quieter colour: "Cheese · Camembert".
 * The list of recent foods has a [title], and each of its products has a button that removes it from the list.
 *
 * @param inStock The products with an active batch.
 * @param onRemove Removes a product from the list of recent foods, or null for a list that is not the recent foods.
 */
@Composable
private fun Suggestions(
    suggestions: List<Suggestion>,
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
                    modifier = Modifier.clickable { onSelect(suggestion) }.testTag(tag),
                    supportingContent = detail?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
                    trailingContent = (suggestion as? Suggestion.OfProduct)?.product?.takeIf { onRemove != null }?.let { product ->
                        {
                            IconButton({ onRemove?.invoke(product.id) }, Modifier.testTag("recent_remove_${product.id}")) {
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

/**
 * Where the values of a scan come from, above the fields: "From Open Food Facts", or that the person must type the
 * name. It also shows the barcode that the food keeps. A product in the inventory needs no note: the name field says
 * that the form adds a batch to it.
 */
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

/**
 * The text below the expiry date while it is the printed date of the GS1 barcode of the scan: the date came from the
 * barcode, with its kind when the barcode gives it. It is null for another date.
 */
@Composable
private fun barcodeDateNote(scan: Scanned?, expiry: ExpiryInput): String? {
    val fromBarcode = AddFoodForm.scannedExpiry(scan)
    if (fromBarcode !is ExpiryInput.Printed || expiry != fromBarcode) return null
    return when (val kind = scan?.printedDateKind?.takeIf { it != DateKind.UNKNOWN }) {
        null -> stringResource(R.string.expiry_help_barcode)
        else -> stringResource(R.string.expiry_help_barcode_kind, stringResource(kind.label()))
    }
}

/** The name of a kind of printed date, for example "Best before". */
@androidx.annotation.StringRes
fun DateKind.label(): Int = when (this) {
    DateKind.USE_BY -> R.string.date_kind_use_by
    DateKind.BEST_BEFORE -> R.string.date_kind_best_before
    DateKind.EXPIRATION, DateKind.UNKNOWN -> R.string.date_kind_expiration
}
