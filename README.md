# CVKE Fridge for Android

[![Android CI](https://github.com/Glebenator/cvkefridge-android/actions/workflows/android.yml/badge.svg?branch=main)](https://github.com/Glebenator/cvkefridge-android/actions/workflows/android.yml?query=branch%3Amain)

A native Android app for food inventory. Scan a barcode or add food by hand. Edit the food, record what you
use or throw away, and check the history. The inventory stays on your phone. You can share it with one other
Android phone on your home Wi-Fi. The app uses Kotlin, Jetpack Compose and Material 3.

CVKE Fridge has three repositories:

| Repository | Contents |
|---|---|
| [cvkefridge](https://github.com/Glebenator/cvkefridge) | The product: plan, glossary, and decisions |
| **cvkefridge-android** | This repository: the Android app |
| [cvkefridge-ios](https://github.com/Glebenator/cvkefridge-ios) | The iOS app, with the same product rules and behaviour |

## Status

- **Home and My Fridge.** You can scan a receipt or a barcode or add food by hand on an empty Home screen.
  Home and the widget show the first date for each food that needs attention. The Home list shows up
  to five foods. Check expired food first. If no date is due soon, Home shows the next food with a date.
  After you use the last food, you can add the latest purchase again. Hidden suggestions stay hidden.
  The totals count each food once in each group, even if you keep it in two places. A food can have
  an expired amount and another amount that expires soon. Tap a count to see the amounts in that group.
  **See all** opens both groups in My Fridge. Its count includes each food only once.
  My Fridge shows one card for each food in each storage area.
  Use the area tabs, the search field, the category and date filters, and the sort control to find food.
  From the default Fridge tab, a search shows matches in all areas. Clear the search to return to Fridge.
  If you select an area or apply a filter first, the search respects your choice. If there are no matches,
  tap **Search all areas** to keep your search text and filters and include other storage areas.
  Tap **Filters**, then **Estimated**. Tap **Expiring** to see estimates due today or in the next two days.
  Estimates include dates that the app calculates after you open, freeze or thaw food. Tap **No date set**
  to see batches without a date. Tap **Add date** or **Add missing date** on a card. If more than one
  amount needs a date, select the amount first.
  The filters count cards. Each card shows the quantity and the first date of the batches that match.
  Use, discard and delete actions on the card apply only to those batches. Tap the card to see all the batches.
  **Clear filters** keeps the area, search text and sort order. Tap **My Fridge** in the navigation bar to clear
  the filters and search text and open the Fridge. The sort order stays.
  The two screens have the contents of FridgeFriend (the `basic_ff` repository), with
  Material 3 components. On Android 12 and later, the colours come from the wallpaper of the phone, unless the person
  turns "Wallpaper colours" off in Settings. On Android 10 and 11, and with the setting off, they are a Material 3
  colour scheme from the green of FridgeFriend. Fresh estimates on food cards have a neutral colour. Other fresh
  dates are green. Dates that expire soon are amber. Long estimates show approximate months or years. The brand
  parts come from the design system of the owner. The decision records are ADR 0006, ADR 0007, and ADR 0008 in the
  cvkefridge repository.
- **The navigation bar.** Home, My Fridge, the add button, History, and Settings (ADR 0008). The Material navigation
  bar is for three to five destinations, so it is full.
- **One add button in the middle of the tab bar.** The add button is larger than a tab and goes 20 dp above the
  navigation bar. It opens the add form from each tab. The form starts with a large "Scan a barcode" card that opens
  the scanner. Two floating buttons on one screen were too much. A long press on the button shows its name.
- **Add food by hand.** One short form: the name, the category, the quantity and the unit, the storage area, and the
  expiry date. The name field suggests the foods of the table of foods and the products in the inventory. A food
  whose name starts with the text comes before a food that agrees only by an alias, and such a food shows the alias
  after its name, for example "Cheese · Camembert". A compatible name adds to the saved food automatically.
  If a name needs a choice, the form shows the saved food, its
  amount and storage area before other food types. Choose the saved food to add more. The form converts
  compatible units. For a different unit, check the amount shown on the choice. If the name can refer to
  different foods, the form asks before you save a separate food. You can add a date if you skip the type.
  The expiry date starts as the estimated date for the food and the
  storage kind, and the form shows it as an estimate. The person can enter the printed date with the Material date
  picker, or select "Clear date". The date is never today by default. "Save and add another" keeps the form open
  with the storage area. The name field of an empty form has a button that opens the scanner.
- **Add with a barcode.** See [The scanner and the product lookup](#the-scanner-and-the-product-lookup).
- **Reminders.** One notification a day, at a time that the person sets, names the food that expires soon. See
  [Reminders](#reminders).
- **Backup and restore.** Save a local ZIP file from Settings. Review a file before you restore it.
  See [Local backup and restore](#local-backup-and-restore).
- **Household sharing.** Pair two Android phones and sync when both apps are open on your home Wi-Fi.
  See [Household sharing](#household-sharing).
- **The screen of a food.** A tap on a card opens the product with its batches in the use-first order. The person can
  edit the product (name, category, unit, note) and each batch (quantity, storage area, date added, expiry date), and
  add a batch. Below the batches is the history of the food. The product can have a photo. See [History, add again,
  and the product photo](#history-add-again-and-the-product-photo).
- **Note.** A product can have one note (ADR 0010 in the cvkefridge repository). The screen of the food shows it below
  the product, and a tap edits it in place. A product with no note has "Add a note". The add form has a note field:
  for a food that the person has, it shows the note of that food, a different text replaces it, and an empty field
  keeps it. The card on My Fridge shows the first line, and the search of My Fridge finds it. An empty note on the
  screen of the food or in the edit form is removed (`inventory/Notes`).
- **Still good?** A batch that is expiring or expired has "+1 day", "+1 week", and "Other date" on the screen of
  the food, when rule 9 of `spec/rules.md` gives the later-date offer (ADR 0014 in the cvkefridge repository). A batch
  with a use-by date, a batch of a strict food, and a batch with a date from its opened date have none. The card then
  says why in one line. Below that line, an expired batch has "Throw away", and a batch with a date from its opened
  date has "Edit amount and dates". An expired batch starts from today, so "+1 day" means good until tomorrow
  (`inventory/LaterExpiry`). The message has "Undo". The new date is a chosen date (ADR 0009), and the screen shows it
  as "Your date". The edit form keeps it while the person does not select another date.
- **Opened food.** A batch that is not opened has "Mark as opened" on the screen of the food (ADR 0013). One tap writes
  a `batchOpened` change, and the message has "Undo". The card then shows the opened date. When the date of the batch
  comes from the opened date, the card says "estimated after opening", and it keeps the expiry date of the batch below
  that date. When the table of foods has no opened days for the food in that storage area, the card says that the
  estimate is missing. The edit form of a batch has the opened date: the person corrects it there, or removes it with
  "Not opened". The dialog for a used quantity has the check box "Record the rest as opened today" when a part of a
  batch with no opened date stays (`inventory/TakeQuantity`). It is not selected at the start: a batch can be more
  than one package. The cards of My Fridge, Home, and the reminder use the same words for such a date.
- **The date type.** A printed date has "The package says" below it in the add form and in the edit form: "Use by",
  "Best before", or "Not known" (ADR 0014). It starts as "Not known". The date scanner and a GS1 barcode fill it in:
  "use by" and an expiration date give "Use by", and "best before" gives "Best before" (`DateKind.dateType`). The
  screen of a food shows the date type with the printed date.
- **Before-date tips.** The screen of a food shows the tips of its expiring batches in the card "Before the date"
  (rule 10 of `spec/rules.md`, ADR 0015). Each text has the words of its source, with the name of the source below it.
  A tip that two batches give shows one time. An expired batch gives no tip. The card says that the advice is about
  the food in general, and it has the statement that the licence of the sources asks for. The app has no screen for
  licences: each card that shows data from a source names that source.
- **History.** The third tab shows what was used and what was thrown away, with a summary. See
  [History, add again, and the product photo](#history-add-again-and-the-product-photo).
- **Use or throw away food.** Swipe to the end to use food. Swipe to the start to throw it away. A swipe always asks for
  the amount. Cancel leaves the stock unchanged. Select All or Half when the amount can be entered exactly, or type
  an amount. The earliest date comes first. An amount with no date comes last. Actions on a filtered card apply only
  to the stock on that card. A tap on the menu or the food screen can record one remaining piece without a dialog.
  Each of these actions, each delete, and each add shows a message with "Undo". Use Delete only for a mistake.
- **Messages.** The result of an action shows as a small card that floats above the content (`ui/NoticeHost.kt`): an
  icon for the kind of the message (done, deleted, information, problem), the text, and "Undo" or "Try again". It
  comes up from below. A swipe to the side removes it. Its time stops while a finger is on it: 4 seconds, or 8 seconds
  with a button, and longer when the accessibility settings of the device ask for more time. A done or a problem
  message gives a short vibration.
- **Storage areas.** The menu of My Fridge opens the screen that creates, edits, and deletes storage areas with their
  storage kind. Fridge and Freezer are fixed. A storage area with food cannot be deleted, and the screen says why.
- **The change log.** The inventory is the replay of a change log in the private files of the app. Each action of the
  person becomes changes with random identifiers. The app runs the replay before the write, and it does not write a
  change that the core rejects. A write that fails leaves a form as it is, with a message. The table of foods is
  `spec/foods.json`: the build copies it into the assets.
- **The good-until date.** The days left, the freshness, the use-first order, and the reminders use the good-until
  date of each batch (rule 5.2 of `spec/rules.md`, ADR 0013 in the cvkefridge repository): the earlier of the expiry
  date and the opened date plus the opened days of the food. Each `batchEdited` change that the app writes has the
  opened date and the date type of the batch. The table of the before-date tips, `spec/before-date-tips.json`, is
  also in the assets (`FridgeApplication.readBeforeDateTips`). When the app cannot read it, the screens show no tip.
- **Navigation.** Jetpack Navigation 3 keeps the back stack. The three tabs (Home, My Fridge, and History) are the
  first screen, and the other screens open above them with no navigation bar.
- **Application ID.** The application ID is `com.cvke.fridge`. The debug build has the ID `com.cvke.fridge.debug` and the name
  CVKE Fridge Debug, so it can be on the same phone as the Play build.
- **CI.** The badge above shows the result of the newest run on `main`. Select it to see all runs.

### What CI checks

The workflow [`android.yml`](.github/workflows/android.yml) runs for each push to `main` and each pull request, on
`ubuntu-latest` with JDK 21.

| Check | Gradle task | Job |
|---|---|---|
| Copy of the shared specification is equal to the cvkefridge repository | `python3 scripts/update-spec.py --check` | `build` |
| Unit tests of the `:core` module, with the shared test vectors | `:core:test` | `build` |
| Debug build | `:app:assembleDebug` | `build` |
| Device test build | `:app:assembleDebugAndroidTest` | `build` (compiled, not run) |
| Lint, warnings as errors | `:app:lintDebug` | `build` |
| Unit tests of the app | `:app:testDebugUnitTest` | `build` |
| Release APK, minified and unsigned | `:app:assembleRelease` | `build` |
| Release bundle for Google Play, unsigned | `:app:bundleRelease` | `build` |
| Device tests on an emulator (API 35) | `:app:connectedDebugAndroidTest` | `device` |

The reports are in the artifacts `android-reports` and `android-device-reports` of each run.

## Receipts

Use "Scan a receipt" for a grocery purchase. The phone reads the picture in memory. Compare the number of
items with the receipt. An unreadable line can be missing. Use "Add missing food" for it. Check the name,
storage area and amount before you include an item. If the reader cannot identify a quantity, enter it.
For an item with no date, use "Add date" to enter the package date. Edit the item to set the date type.

The reader accepts item codes before or after the name. It uses prices to find the item lines. It ignores
payment details and removes a matching purchase for a void or a refund. A damaged name stays unchecked.
Save writes only the selected food entries. One Undo removes the whole purchase.

If you correct a name, you can ask this phone to remember the correction. On the next receipt the app shows
the suggestion next to the original label. Check it before you include it. This also works if you saved the
printed name before. Save the printed name again to stop that suggestion. The phone keeps up to 128 pairs
of label hashes and purchase IDs in local settings. It does
not share them or include them in a backup. Use "Forget receipt corrections" in Settings to remove them.

## The scanner and the product lookup

- **The scanner.** A camera preview (CameraX, `CameraXViewfinder` of `camera-compose`) and the barcode reader of ML Kit
  read EAN-13, EAN-8, UPC-A, and UPC-E all the time. A barcode counts when the camera reads the same number two times
  in one second, and its check digit is correct. One package gives one scan: the scanner ignores the same barcode for
  3 seconds. A read gives a short vibration, and screen readers hear "Looking up barcode …". The top app bar has a
  light button when the camera has a flash. A tap on the picture focuses the camera there. After 10 seconds with no
  barcode, a hint says what helps. On a wide screen, the panel is at the side of the camera.
- **GS1 2D barcodes.** The reader also reads GS1 DataMatrix, and a QR Code or a Data Matrix with a GS1 Digital Link
  URI (any domain, `/01/<gtin>` in the path, `15=` or `17=` in the query string). The GTIN (AI 01) goes to the
  lookup. The expiration date (AI 17), or else the best before date (AI 15), goes into the add form as the printed
  date, and the field says "from the barcode"; the person can change it. Day 00 is the last day of the month, and the
  century of the year follows the GS1 General Specifications 26.0 (section 7.12). A QR Code with no GS1 data, for
  example a web link, is not a barcode for the app: nothing happens, and the app does not open it (`lookup/Gs1.kt`).
  ML Kit does not read GS1 DataBar, so a DataBar Expanded is not read.
- **No camera and no permission.** "Type the barcode" and "Add by hand" are always below the camera, so the feature
  works with no camera. Before Android asks for the camera, the screen explains why the app needs it. When the person
  does not allow the camera, the screen says so and can ask again. When Android does not ask again, "Open settings"
  opens the settings of the app, and the screen reads the permission again when the person comes back. The manifest
  declares the camera as not required.
- **The product lookup.** First the inventory: when a product has the barcode, the form adds a batch to it, with no
  network. Then the cache on the phone, and then Open Food Facts (API version 2, HTTPS, only the fields that the app
  uses). The add form opens with the name (the brand and the product name), the category, the food of the table of
  foods when the name clearly names one (then the date is an estimate), and the quantity of the package when it is
  reliable. The form says "From Open Food Facts" and shows the barcode that the food keeps. Each value stays editable.
- **The storage area of a scanned product.** The lookup also gets the storage text of the product: the text on the
  package about how to keep it. The core makes the storage hint from it (rule 8 of `spec/rules.md`, ADR 0011 in the
  cvkefridge repository): a temperature in the text, for example "-18 °C", and then the category tags, for example
  `en:frozen-pizzas`. The form selects a storage area of that storage kind. With no hint, the food of the name gives
  the storage area, as for a typed name. An area that the person selected stays. The table of the rule is
  `spec/storage-hints.json`: the build copies it into the assets.
- **Storage tips.** The add form and the screen of a food have the card "Storage tips" (ADR 0012 in the cvkefridge
  repository). Its first part is the storage text of the product, with a check mark and the words "From the package".
  A scan puts the storage text on the product, in the `productSaved` change, so the screen of the food shows it
  later. Its second part is the general advice for the food of the table of foods: the usual place, and for each
  storage kind the time that the food keeps and the tip of the USDA FoodKeeper data. The card says for each part
  where it comes from. The general advice is also there for a name that the person types. On the screen of the food
  the card is below the batches. A food with no storage text and no general advice has no card.
  "Save and scan next" saves and shows the scanner again, with the message "… added" and "Undo" above the panel, so
  the message does not cover the buttons of the panel. "Save" closes the form and the scanner.
- **Failures.** A barcode that Open Food Facts does not have: the form opens with the barcode, and the empty name has
  the focus. No connection, a timeout, too many lookups, or a server error: the scanner says which, and offers "Try
  again", "Enter by hand" (the form with the barcode), and "Scan again". A typed number with a wrong check digit gets
  a message. The app never sends a lookup again by itself, and it sends not more than 30 lookups in one minute.
- **The lookup pause.** After a timeout, a server error, or a refusal of Open Food Facts, the app sends no lookup by
  itself for 5 minutes (ADR 0018). A scan in this time opens the form at once with the barcode, and the form says
  that Open Food Facts did not answer. The inventory and the cache still answer. "Try again" sends a request also in
  the pause, and an answer of the server ends the pause. A failure of the connection of the phone starts no pause.
- **What the lookup sends.** Only the barcode number, in the request to `world.openfoodfacts.org`. The User-Agent is
  `CVKEFridge-Android/<version>`, with no data about the person. The scanner says this below the camera. A camera
  picture stays in memory for one read. The app writes no names, barcodes, or pictures to logs.
- **The cache.** A found product goes into `product-lookups.json` in the private files of the app (up to 1000
  products), with its storage text. "Not found" and a failed lookup do not go into it. The app excludes this cache
  from backups. A product that the cache got before the storage text has none, and its storage hint comes from
  its tags.
- **The HTTP client.** The lookup is one GET request, so the app uses the HTTPS client of Android
  (`HttpsURLConnection`) with timeouts of 10 seconds, and `kotlinx-serialization-json` for the answer. It has no HTTP
  library. A cancelled lookup closes its connection.
- **ML Kit.** The barcode model is in the app (`com.google.mlkit:barcode-scanning`), so the scanner works with no
  connection and with no Google Play services, and the app downloads no model. It costs about 1 MB of model files and
  a native library of 3 to 6 MB for each ABI. The universal release APK has all four ABIs. A Play download has one.
  ML Kit sends data about its use to Google through the transport "cct" of the Firebase transport runtime. The
  manifest removes that transport, so the runtime does not keep or send the data. Logcat then shows "Transport backend
  'cct' is not registered".
- **The date scanner.** "Scan date" below the expiry date of the add form and of the edit form of a batch opens the
  date scanner (`ui/DateScanScreen.kt`). The camera reads the text near the scan window with the text recogniser of
  ML Kit, on the phone, and `inventory/PrintedDates` finds the dates in it: numbers in each usual order, a month and a
  year (the last day of the month), month names in six languages, and the Canadian form `27 JA 30`. The label words
  give the kind of date (use by, best before, expiration). A packaging date, a production date, a sell-by date, and a
  lot number are not offered. The scan never saves by itself: when two reads agree, the panel asks "Is this the date
  on the package?", with the read text and the label. A text that can be two dates (`03/04/27`) shows both, in the
  order of the locale, and the person selects one. A date more than 30 days ago has a warning that the camera can
  read a digit wrong. "Use this date" puts it in the form as a printed date, as the date picker does, with the date
  type that the label words give. A read with no label words keeps the date type of the form. "Enter the date" opens
  the date picker, so the screen works with no camera. Nothing leaves the phone, and the app keeps no picture.
- **ML Kit text recognition.** The model for the Latin alphabet is in the app (`com.google.mlkit:text-recognition`,
  the bundled model), so the date scanner works with no connection and with no Google Play services. It is large: a
  native library of 6.8 MB (armeabi-v7a) to 11.6 MB (x86_64) for each ABI, and 1.3 MB of model files. The universal
  release APK grew from 27.2 MB to 70.0 MB on 17 November 2026; a Play download for arm64-v8a grows by about 12.8 MB.
  The manifest rule for the transport "cct" also covers it.
- **Rules for the shared specification.** The shared specification has the storage hint of a looked-up product
  (rule 8). It has no other rules for barcodes or for the product lookup yet. The package `lookup/` has the smallest
  rules that work, in plain Kotlin with unit tests. They must go
  into `spec/` of the cvkefridge repository, so that the iOS app gives the same results: the one form of a barcode
  and its check digit (`Barcodes`), the category from the tags of Open Food Facts, the food that a name clearly names,
  the name with the brand, the quantity of a package (`ProductMapping.kt`), and one barcode for one product
  (`InventoryActions`), the GTIN and the date of GS1 data (`Gs1.kt`), and the dates of the text of a package
  (`inventory/PrintedDates.kt`).

## History, add again, and the product photo

- **Where History is.** History is the third tab of the navigation bar, after Home and My Fridge. It is a destination
  at the top level: it shows all food that ended, not a part of one food or of one screen. The Material navigation bar
  is for three to five destinations of the same importance, and a destination in a menu or in Settings is hard to
  find. Home and My Fridge do not change. The add button is in the middle of the bar on each tab, also on History.
- **The list.** One entry for each use and each throw away, the newest first, with a header for each day: "Today",
  "Yesterday", or the date. An entry has the photo or the category icon, the name, the quantity with its unit, and the
  outcome in words with its icon: the outcome is never only a colour. Screen readers hear an entry as one item, for
  example "Whole milk, 1 l, Used, Today". A tap opens the screen of the food. Three Material segmented buttons show all
  entries, the used food, or the thrown-away food. They stay at the top of the screen while the list scrolls. A delete
  is for a mistake, so a deleted batch or product is not in the history (rule 7.2 of the shared specification).
- **The summary.** A card at the top counts the batches that were used and the batches that were thrown away in this
  month, the last month, or all of the history, with the quantities: one sum for each unit, so 1 l and 500 g are not
  added. A batch with two entries counts one time. A batch that was partly used and partly thrown away counts for each
  of the two outcomes. The card also names the three foods with the most thrown-away batches. It has counts and
  quantities only: the app has no prices, so it does not show money or other values. A month is a calendar month on
  the phone. With no entry in the period, the card says so.
- **Empty, loading, and failure.** With no history, the screen says "Nothing used or thrown away yet", and it says when
  entries come. A filter with no entry says "Nothing used yet" or "Nothing thrown away yet". While the change log
  loads, the screen shows the spinner. When the log cannot be read, it says so and has "Try again".
- **Speed.** The view model calculates the list and the summaries off the main thread, together with the content of
  Home and My Fridge, so History is ready when it opens. The list is lazy. With a change log of 3000 ended batches,
  History opened at once on the emulator, and it scrolled with the same frame times as My Fridge with the sample. The
  emulator draws with an emulated GPU and the build was the debug build, so this test does not show the frame times
  of a phone.
- **The history of one food.** The screen of a food shows its history below its batches: for each outcome the
  quantity and the number of batches, the first five entries, and "Show all".
- **Add again.** On a food card in My Fridge, tap the plus button. Check the quantity, storage area and date.
  Tap "Save". This takes two taps when the card is visible and the values are correct. The product screen route
  takes three taps. Tap the card, "Add more" and "Save". The count excludes scrolling. Screen readers offer
  "Add again" on the card and on each History entry. History also works when the last batch ends.
- **Repeat purchases.** The form uses the same product. A selected storage area takes priority. Otherwise, the
  form uses the area of the latest purchase if the area still exists. You can correct that area before you
  freeze or thaw the food. A move into or out of a freezer counts as freezing or thawing. This move and all
  later moves leave the area for the next purchase unchanged. The usual quantity is the most frequent purchase
  quantity. The latest purchase breaks a tie. A known barcode uses the latest purchase quantity and
  works offline. A partial move does not count as a purchase. For example, buy six, freeze four and thaw one.
  The next purchase still starts at six. If the quantity is outside the limits of the form, the field keeps its
  editable default. The stored quantities do not change.
- **Dates and saving.** A new package keeps the printed date from its barcode. Otherwise, the form shows an
  estimate from today or leaves the date empty. It does not copy the previous printed, opened, frozen or thawed
  dates. You can change the date before you save. Two quick taps on "Save" add one batch. To record a second
  purchase, use "Save and add another" or "Save and scan next".
- **Recent foods.** An empty name field of the add form suggests the five foods that the person added, used, or threw
  away last, the newest first, below the word "Recent". A food in the inventory says "In your inventory", and a food
  that the person has none of now says "You had this before", also in the other suggestions. A selected recent food
  gets its storage area and its usual quantity. Each recent food has a button with a cross that removes it from the
  list. It comes back when the person adds, uses, or throws away some of it again. The list of removed foods is in a
  small file on the phone (`settings/RecentSettings.kt`), not in the change log. A form after a scan does not show
  recent foods.
- **The product photo.** The screen of a food has "Take a photo" and "Choose a photo", and "Change photo" has the
  same two (ADR 0008). "Choose a photo" opens the photo picker of Android (`ActivityResultContracts.PickVisualMedia`,
  pictures only). The picker gives the app only the picture that the person selects, so the app needs no storage
  permission. On a phone with no photo picker, Android opens its document picker, which also needs no permission.
- **Take a photo.** "Take a photo" opens the camera app of the phone (`ActivityResultContracts.TakePicture`). The
  manifest declares the camera permission for the scanner, so Android refuses `ACTION_IMAGE_CAPTURE` until the person
  allows the camera. Before Android asks, a dialog explains why. When Android does not ask again, a dialog says so and
  opens the settings of the app. "Choose a photo" is always there. With no camera or no camera app, only "Choose a
  photo" is there. The camera app writes the picture into a new file in `cache/camera` through the FileProvider of
  the app (`res/xml/file_paths.xml`), which gives it only that one file. The app makes the photo from the file, and
  then deletes the file. A file of a capture that did not come back goes at the next start, when it is older than one
  day. The manifest names `IMAGE_CAPTURE` in `<queries>`, so that Android 11 and later show the app the camera app.
- **A photo in the add form.** The add form has a photo field at its end, for a new food and for a food in the
  inventory with no photo. The app makes the photo at once into `cache/prepared-photos`, and the form keeps its path,
  also when Android stops the app in the background. When the form saves, the product gets the photo. "Remove" and a
  new photo delete the earlier prepared file. The prepared file of a form that closed with no save goes at the next
  start, when it is older than one day.
- **The photo file.** The app reads the picture one time, off the main thread, and keeps no reference to it.
  `ImageDecoder` turns the picture as its EXIF orientation says and decodes it with its longest edge at 1024 pixels,
  so a very large picture needs little memory. The app writes it as a JPEG (quality 85) with no metadata, so the
  location and the time of the picture do not go into it. The file is `photos/<product>.<random>.jpg` in the private
  files of the app. A manual backup includes this JPEG. The app does not upload it. The picker result
  also arrives after Android stopped the app while the picker was open. While the app makes the photo, the screen says
  "Adding the photo". A picture that cannot be read gives a message, and the product keeps its photo.
- **Change, remove, and delete.** The photo is at the top of the screen of the food, with "Change photo" and "Remove
  photo". A remove has "Undo". A removed photo, and the photo of a deleted product, stay in the folder while the
  message with "Undo" is on the screen, so that "Undo" brings them back. When the message closes, and at each start,
  the app deletes the files that no product needs: removed photos, photos of products that are not in the inventory,
  older photos of a product, and files of a write that stopped.
- **Thumbnails.** The cards of My Fridge, the cards of Home that need attention, the entries of History, and the
  foods that were thrown away most often show the photo in the place of the category icon. The icon shows while the
  photo loads and when the product has no photo. A photo is decorative, because the name of the food is next to it.
- **The loader.** A small loader of the app decodes each photo with a sample size for the size on the screen, off the
  main thread, and keeps the results in an `LruCache` of an eighth of the memory of the app. A photo in the cache is
  there in the first frame. The app does not use Coil: the photos are its own JPEGs of not more than 1024 pixels on
  the phone, so one decode with a sample size and a cache do the work, with no new library and no network code.
- **Rules for the shared specification.** The shared specification has no rules for this piece yet. These rules are
  in plain Kotlin with unit tests, and they must go into `spec/` of the cvkefridge repository, so that the iOS app
  gives the same results: the order, the day headers, the filter, the periods, the summary, and the ranking of the
  thrown-away foods (`history/HistoryContent`), the values of "Add again" and the list of recent foods
  (`inventory/AddAgain`), and the photo of a product. The `Product` of the core has no photo, as the glossary says it
  can have, so the app keeps the photo in its own folder by the identifier of the product (`photo/PhotoFiles`). A
  photo is not in the change log yet.

## Household sharing

Sharing is off at first. Each phone works on its own. Sharing uses a direct connection between two Android
phones. It needs no account, relay or internet service. There is no automatic cloud backup.

**Check both inventories first.** Both people receive all changes, including history, previous values, deletions
and changes that you undid. This includes food names, quantities, dates, storage areas, barcodes, notes, package
text, change times and random phone IDs. Purchases entered separately on the two phones count twice.
Only saved food entries from a receipt go into the log. Photos, receipt images, the receipt transcript,
reminder schedules and local preferences stay on each phone. A shared deletion can remove a product and
its local photo. Keep a private backup of each phone before you start.

1. Connect both phones to your home Wi-Fi. Open **Settings** and select **Household sharing** on each phone.
2. Read the explanation. To continue, tap **Set up sharing**. On Android 17 or later, allow access to nearby
   devices if Android asks. If you decline, you can continue to use the inventory on this phone. To try again,
   use the permission button or open the app permissions in Android settings.
3. On one phone, select **First phone**. On the other, select **Second phone**. Enter the address that
   the first phone shows. Tap **Connect to the first phone**.
4. Put the phones side by side. Compare all 16 groups of the code. If any group differs, cancel on both phones.
   If all groups match, tap **Codes match. Pair and sync** on both phones.
5. Wait for **Sync complete**. If only one phone saved the pairing, unpair it and start again.
   When Home or My Fridge shows a sync message, tap it to see what to do.
6. The app can reconnect after a restart. If a phone or router changes its address, use
   **Check Wi-Fi and addresses**. Enter the other address and confirm. The phones keep their pairing.

Keep both apps open on a main tab or on the sharing screen. Return from food details, forms and backup screens
to resume sync. A phone listens for the paired phone and tries to sync on opening or after a change.
Sharing waits while **Undo** is visible. You can undo the last change or let the message close.
When you leave a paired app, the Undo offer ends. A failed Undo still offers a retry.
The app does not poll in the background. Use **Pause sync** to work separately. Use **Resume sync** to check both logs.
**Unpair** removes the local pairing. Each phone keeps the data it already received. Unpair on both phones.

### If sync stops

- Check the Wi-Fi and both addresses. The phones need different private IPv4 addresses on one subnet.
  A VPN, a mobile network or Wi-Fi that isolates devices prevents sync. A new address may need approval.
- If a phone loses its key, unpair on both phones. Compare a new code before you share again.
- If both people changed the same food, open **Review changes** on both phones. Look at what is left.
  Select the changes to keep for each food. To keep the changes from the first phone, select **This phone**
  on that phone and **Other phone** on the second. When both people used the last of one item on the same
  day, you can record the full amount once. The app does not guess how much each person used.
- If two foods have the same barcode, select the food that a scan should open. The other food loses only
  the barcode. Its stock and history stay separate.
- Tap **See result**. Check the food, amounts, storage areas and dates. Tap **Confirm result** on each phone.
  The two results must agree. If a phone changes its inventory before confirmation, check the new result.
  Keep both apps open until sync ends. A choice alone cannot change either inventory.
- If **Review changes** is not available, the app cannot apply a correction safely. This can occur after
  a storage area change, when an action depends on an earlier change, or when there is not enough room
  in the log. Each phone keeps its own records.
- If the conflict remains, pause sync on both phones. You can keep separate copies. To use one inventory,
  first save a private backup of each phone. Compare the copies. Agree on one inventory and add missing
  entries to it. Save a new backup. Restore it on the other phone only if you agree to replace its records
  and photos. A restore stops sharing on that phone. On the phone with the chosen inventory, tap
  **Unpair**. Pair again only if you want to share the restored history.
- An interruption can occur after one phone saves the result. Open both apps and tap **Sync now**.
  Each phone checks the immutable change IDs again. It saves each change only once.

### Connection and inventory checks

The app targets SDK 37. Direct sockets use the Android
[local network permission](https://developer.android.com/privacy-and-security/local-network-permission)
on Android 17 and later. The app checks access before a session and on resume. It uses `ACCESS_NETWORK_STATE`
to check the Wi-Fi route. It uses no location permission, network scan or
[service discovery](https://developer.android.com/reference/android/net/nsd/NsdManager.html).
It binds to the approved Wi-Fi address and uses TCP port 47627. The peer must have a direct route on that
Wi-Fi interface. A new network stops the session. While the app is open, it can reconnect if the local
IPv4 address, subnet prefix and router address match. Older pairs must confirm the addresses once.
These addresses do not identify a Wi-Fi network. Another network with the same addresses can see
connection attempts, addresses and the port. The app checks the paired certificate before it sends
any inventory. Pause sync before you leave home if you want to prevent connection attempts.

The first connection exchanges only protocol information and public certificates. The comparison code covers
both certificates. The private keys stay in [Android Keystore](https://developer.android.com/privacy-and-security/keystore).
Each [TLS](https://developer.android.com/privacy-and-security/security-ssl) 1.3 connection verifies both certificates.
The app accepts only the verified peer. Pairing data stays outside backups.

Android sharing uses protocol version 3. Update both apps. The pairing file has its own version so
an app update can keep the verified keys. There is no iOS sharing mode.
The app sorts changes by time and ID. It compares SHA-256 digests and can send only the records after a common
prefix. It checks the full result on both phones before either saves it. Each phone checks its local log again
and replaces it in one file move. The two file moves are separate.

The checks use the [backup limits](#file-checks), a limit on repeated scans of the log and a 60-second
transfer limit. Independent purchases can combine. Two uses of the same batch can combine only if both exact
quantities fit. The app can combine a name or note change with a purchase, opening, use or disposal.
The unit, category, food type, barcode and storage text must stay the same. Opening and using food can
combine if some of it remains. Two opening dates must match. If both phones undo the same action,
the app keeps both records and cancels the action once. Each Undo of a split must have both parts.
Other changes to the same batch, conflicting food or storage records, different changes with one ID and
duplicate barcodes can stop sync. The app does not choose a winner.

A review stays in memory. The app checks both input histories and the result before saving. It keeps all
original records. It adds Undo records for replaced changes and records the actions that still apply in
their original order. It gives a new purchase or split a new ID and updates the actions that refer to it.
Both phones check the complete result. Until both people agree, the app does not send these details to
notifications or save them in screen state. If you cancel, close the app or leave the sharing screen,
you may need to select the changes again.

### Splits and Undo

A split has two linked records from one phone at consecutive times. The remaining quantity and the new
portion must add up to the quantity before the split. **Undo** must cancel both records together. If a
portion has a second split, its Undo must come before the Undo of the first split.

For example, both phones show 6 cups of soup. One phone splits off 4 cups and cancels the split offline.
The other phone records the use of 1 cup. After sync, both phones show 5 cups and one use of 1 cup.
This works even if the two phones record changes at the same time. The cancelled split stays in the log.
It has no effect on stock after a restart or another sync.

The app checks the exact quantity for each active split. For a cancelled split, it checks the links, food,
times, portion and storage history. It checks the old quantity when the records show what the phone saw.
The order of changes from different phones cannot always show this. For example, the other phone can
change or delete an empty storage area while the first phone cancels a move to it.

Sync stops if one phone cancels a shared split and the other phone edits either portion. A change to the
food can also stop sync. The app can refuse changes if one phone edits the same stock between a split and
its Undo, gives two records the same time, or cancels a split from another phone after a related edit.
Use the steps in [If sync stops](#if-sync-stops) if the app cannot resolve the conflict.

## Local backup and restore

Open **Settings** and select **Backup and restore**.

1. Select **Save backup**. Select a local folder in the Android file picker.
2. Wait for **Backup saved and checked**. Keep the ZIP file intact. Keep a private copy off this phone.
   If you lose the phone, you lose the copies that you kept only there.
3. To restore a file, select **Choose backup**. Select a CVKE Fridge ZIP file for Android that you trust.
4. Check the date and compare the counts. Select **View foods** to check the names and quantities on each list.
5. If the phone has data, select **Save current data first**. Wait for the check to finish.
6. Select **Restore backup**. To skip step 5, select **Restore without saving a copy** instead.
7. Confirm the replacement only if you want to remove the current records and photos. Select **Cancel** to keep them.

**Keep the file private.** Anyone with the file can read it. It includes the full change log and saved product
photos. The log includes barcodes, notes, storage areas, batch dates, quantities, history and changes that you undid.
It can contain earlier values and records that you deleted. A restore replaces the inventory and stops sharing.

Your phone keeps its identifier for new changes, settings, hidden recent foods and reminder schedule.
The file excludes lookup results from the cache, pending camera pictures, removed photos and drafts.
The app updates the widget and any visible reminder after a restore. Automatic backup and device transfer stay off.
The iOS app cannot restore this Android file.

If the app cannot read the current inventory, select **Try again**. The app blocks replacement until the read
succeeds. You can also restore the file on another Android phone.

If you cancel a save, the file picker can leave an empty or incomplete file. Do not use that file.
To make a new copy, save again and wait for the app to check it.

### File checks

The Android app writes a ZIP file with `backup.json`, `changes.jsonl` and one `photos/<product>.jpg` for each
saved photo. The index has the format name, version, creation time, number of changes and SHA-256 digests.
The digests detect damage. They do not identify who made the file.

The app checks the ZIP structure, sizes, digests, identifiers, replay and JPEGs in a private folder.
It gives each photo a new local file name. Before replacement, it checks the private files and the current
inventory again. If the records or photos changed during the review, select the backup again.
The last file move installs the new log. If the process stops before that move, the app puts the old photos
back before either store opens. After that move, the new log and photos are both in place.

Version 1 permits 50,000 changes in a log of up to 16 MiB, with up to 512 KiB per line.
It permits 4,096 JPEGs of up to 4 MiB each. The longest edge is at most 1,024 pixels.
The log and photos together can use up to 512 MiB. The ZIP file can use up to 520 MiB.
If a limit prevents a backup, the app stops the operation. It does not remove records to meet a limit.
Keep enough free space for the ZIP file and the unpacked data during a restore.
The app replays the full log. A long log with many batch deletions can take more time to check.

## Reminders

- **What the reminder says.** Not more than one notification a day, at a time that the person sets (09:00 at the
  start). It names the foods with a batch that expires within the lead time or expired yesterday: "3 items need
  attention" and "Chicken thighs, Baby spinach and 1 more". The expanded notification has one line for each food,
  for example "Expires today, estimated: Baby spinach", up to five lines. The days left are first, because Android
  cuts a long line at its end. A food with more than one batch is one line.
  When no food needs attention, there is no notification. A new reminder replaces the reminder of an earlier day.
- **Lead time.** "On the expiry date", "1 day before", or "2 days before" (the default). Two days is the "expiring"
  rule of the shared specification, so each food in the reminder is in the filters "Expiring" and "Expired" of My
  Fridge. A longer lead time would name food that this list does not show.
- **An expired batch is in one reminder only.** It is in the reminder of the first day after its expiry date. After
  that, Home and My Fridge show it, and the reminder does not name it again each day.
- **A tap on the reminder** opens My Fridge with "Expiring" and "Expired" on, in all storage areas, also when the app
  is open: the screens above the tabs close. The notification goes away after the tap. When the person uses or throws
  away the food in the app, a reminder that is shown changes, or goes away when no food needs attention. The
  notification has no actions: a reminder names more than one food, and "used" or "thrown away" needs a quantity and
  an undo, which the app has and a notification does not. On a locked screen, the notification shows only the number
  of foods.
- **Where the settings are.** Settings is a tab of the navigation bar (ADR 0008). It has the reminders and, on
  Android 12 and later, "Wallpaper colours" (on at the start). The setting is in `appearance.json`, a typed DataStore
  in the private files of the app. The activity waits for this small file before it draws, so the colours do not
  change after the start. The reminder part of the screen has the switch, the time (the
  Material time picker, with the 12-hour or the 24-hour clock of the phone, and a keyboard input), the lead time, the
  date and the time of the next reminder, and the words "The time is approximate". The debug build also has "Send a
  test reminder". The release build does not have this button.
- **The permission.** The app never asks for notifications at the first start. When the inventory has food with an
  expiry date, Home offers reminders once, below the totals ("Turn on" and "Not now"). Before Android asks, a dialog
  explains the reminders. When the person does not allow notifications, reminders stay off, and Home does not offer
  them again: the switch in Settings stays. When Android does not ask again, the switch opens a dialog with "Open
  settings", which opens the notification settings of the app. When the person comes back with notifications on,
  reminders go on. When the person turns off the notifications of the app or the category "Expiry reminders" later,
  Settings says so each time it opens, with the action that fixes it. Before Android 13 there is no question, and the
  same checks apply.
- **The schedule.** An inexact alarm of `AlarmManager` (`setAndAllowWhileIdle`, `RTC_WAKEUP`), not WorkManager and not
  an exact alarm. The Android guidance for "a user-specified action that should happen after a specific time, even if
  the system is in idle state" is this call. Android delivers it not before the time, and on Android 12 and later
  within one hour after it when no battery saving is on. In Doze it can still go off, but later. A job of WorkManager
  waits for a maintenance window in Doze, and Android can delay the jobs of an app that the person does not open for
  days by up to a day. An alarm has a quota of at least one each hour, and one each day for a restricted app. The app
  does not need the permission for exact alarms. When the alarm goes off, a broadcast receiver reads the change log,
  runs the replay of the core, and decides off the main thread, in a few milliseconds. It does not need the app to be
  open that day.
- **Dates and clocks.** The app keeps the date of the next reminder, not an instant. The instant comes from that date,
  the time of the reminder, and the time zone of the device. After a restart of the phone, an update of the app, a
  change of the clock or of the time zone, and each start of the app, the receiver sets the alarm again, so the
  reminder stays at the same time on the clock of the phone, also across daylight saving time. When the phone was
  off at the time of the reminder, the reminder of today comes when the phone is on again; the reminders of earlier
  days do not come. The receiver for these broadcasts is on only while reminders are on.
- **Storage.** A typed DataStore (`androidx.datastore:datastore-core`) with a JSON serializer of
  `kotlinx-serialization`, in `reminders.json` in the private files of the app: one small immutable value with its
  defaults and its checks in one tested place, and no protobuf plugin. A missing value gets its default. A damaged
  file becomes the default settings. The app excludes these settings from backups.
- **Rules for the shared specification.** The shared specification has no rule for reminders yet. The package
  `reminder/` has the smallest rules that work, in plain Kotlin with unit tests. They must go into `spec/` of the
  cvkefridge repository, so that the iOS app sends the same reminders: which batches are in the reminder of a date
  and in which order (`ReminderRules`), the lead times and their default, the dates of the schedule (`ReminderSchedule`),
  and the text of the notification (`ReminderText`).

## Build and run

1. Open this folder in Android Studio.
2. Use JDK 21 or later for Gradle. The wrapper uses Gradle 9.6.0 and Android Gradle Plugin 9.4.1.
3. Install Android SDK platform 37. The minimum supported API is 29.
4. Run the `app` configuration on a device or an emulator.

From a terminal:

```sh
./gradlew :core:test :app:assembleDebug :app:lintDebug
```

On Windows, use `.\gradlew.bat`.

## Release build

Google Play needs an Android App Bundle (AAB) signed with an upload key. Without an upload key, `assembleRelease` and
`bundleRelease` make unsigned output. CI builds them this way.

1. Make an upload key once. Keep it outside this folder, and keep a backup copy and the passwords in a safe place.
2. Make `keystore.properties` in this folder. Git ignores it. It has the keys `storeFile`, `storePassword`,
   `keyAlias`, and `keyPassword`. You can also use the environment variables `CVKE_UPLOAD_STORE_FILE`,
   `CVKE_UPLOAD_STORE_PASSWORD`, `CVKE_UPLOAD_KEY_ALIAS`, and `CVKE_UPLOAD_KEY_PASSWORD`. They have priority over the
   file.
3. Increase `versionCode` in `app/build.gradle.kts` for each upload.
4. Run `./gradlew :app:bundleRelease`. The bundle is `app/build/outputs/bundle/release/app-release.aab`.

## Tests

- **Unit tests** (`core/src/test`) cover the product rules in `:core`. Each file in `spec/vectors/` has one test class,
  for example `CalendarDateVectorsTest`. It runs each case of the file through the core and compares the complete
  expected result. A test fails when its vector file or section has no cases. `ChangeCodecTest` checks the JSON codec
  of the change log. `AppVersionTest` checks the version label.

  ```sh
  ./gradlew :core:test
  ```
- **Unit tests of the app** (`app/src/test`). `InventoryContentTest` checks what the two screens show for an inventory
  and a date: the batches and the totals of Home, and the cards, the filters with their counts, and the sort orders of
  My Fridge. `FoodDetailTest` checks what the screen of a food shows for an opened batch, for the later-date offer,
  and for the before-date tips. The tests in `inventory/` check the logic of the forms and the actions with no device: the quantity
  text, the food of a name and the estimated date (`AddFoodFormTest`), the storage tips (`StorageAdviceTest`), the
  edit forms with the date type and the opened date (`EditFormsTest`), the changes
  of each action and their result in the replay (`InventoryActionsTest`), and the instants of new changes
  (`NewChangesTest`). The tests in `lookup/` check the barcodes and their check digit (`BarcodesTest`), the answers of
  Open Food Facts and the request (`OpenFoodFactsTest`, with answers of the API in `src/test/resources/openfoodfacts`),
  the name, the category, the food, the quantity, and the storage kind of a looked-up product (`ProductMappingTest`),
  and the cache,
  the limit of requests, and the lookup pause (`ProductLookupTest`). `Gs1Test` checks the GTIN and the date of GS1 element strings and GS1
  Digital Link URIs, also with bad data. `PrintedDatesTest` checks the dates, the kinds, and the excluded dates of the
  text of a package. `ScanDebouncerTest` checks which reads of the camera count. The tests in
  `history/` check the order, the days, the filter, the periods, the summary, and the thrown-away foods of the
  history (`HistoryContentTest`). `AddAgainTest` checks the values of "Add again", the recent foods, and the form that
  they make. The tests in `photo/` check the names of the photo files, the files that no product needs, the sizes
  (`PhotoFilesTest`), and the save, remove, undo, new read, and cleanup of the photo store in a folder of the computer
  (`PhotoStoreTest`). The tests in `reminder/` check which batches are in a reminder (`ReminderRulesTest`), its text
  with the English string resources and their plurals (`ReminderTextTest`), the dates and the instants of the schedule
  across midnight, daylight saving time, and time zone changes (`ReminderScheduleTest`), the default settings and their
  file (`ReminderSettingsTest`), and the notification access (`NotificationAccessTest`).

  ```sh
  ./gradlew :app:testDebugUnitTest
  ```
- **Device tests** (`app/src/androidTest`) run the real app. A test writes a change log on the device and then starts
  the activity. `InventoryScreensDeviceTest` checks the screens with no food, the totals and the batches of Home, and
  the tabs, the chips, the search field, and the sort control of My Fridge. `InventoryChangesDeviceTest` adds food by
  hand, records food as used with a swipe and undoes it, throws away a quantity, edits a batch, and creates a storage
  area. It reads the screen and the replay of the change log on the device. `BarcodeDeviceTest` goes from a typed
  barcode to a saved food through the scanner, the lookup, and the form, and checks "not found" and "no connection".
  It also checks that a frozen product goes to the Freezer from its storage hint, that the form shows the text
  of its package, and that the product keeps the text. It also checks a GS1 DataMatrix and a GS1 Digital Link QR Code
  (the GTIN goes to the lookup, the date into the form) and a QR Code with a plain web link (nothing happens).
  `RepeatPurchaseDeviceTest` checks the card shortcut, cancellation, rotation, double taps, Undo, a second purchase
  and offline scans of a product with no stock. It uses `TestScanReads` for the barcode and the package date.
  `DateScanDeviceTest` reads a date into the add form and into the edit form of a batch, with the two dates of
  `03/04/27` and the warning for a date long ago. These tests give the reads with `TestScanReads` in the place of the
  camera and its reader, because the emulator of CI has no camera: they do not prove the reading of a real package.
  `InventoryChangesDeviceTest` also checks the general advice for a typed food. `OpenedFoodDeviceTest` records a
  batch as opened and undoes it, records the rest of a used batch as opened, checks "Still good?" for a check food and
  the reason for no later date for a strict food and for a use-by date, saves the date type and removes the opened
  date in the edit form, and checks that an expiring batch shows its tips one time and an expired batch shows none.
  `InventoryScreensDeviceTest` also checks that a tap on My Fridge in the navigation bar shows the Fridge with no filter.
  The test runner (`DeviceTestRunner`) gives the app a fake server in the place of the internet, so the device tests
  never call Open Food Facts. `HistoryDeviceTest` records food as used and as thrown away and finds it in History
  with its outcome, uses the filter, adds a food again from a history entry and reads the new batch in the change log,
  and gives a product a photo, finds it again after a restart, removes it with undo, and waits until its file is gone.
  It also takes a photo with the camera after the explanation of the permission, checks that the picture of the camera
  is gone, and saves a new food with a photo from the add form. The test runner gives the app a photo picker and a
  camera app with no screen (`TestPhotoPicker`, `TestPhotoCamera`), so the device tests do not drive other apps. The
  camera test gives the app the camera permission with the shell. `SettingsDeviceTest` turns the wallpaper colours off
  in the Settings tab and finds them off after a restart. `BarcodeReaderDeviceTest` draws barcodes in a picture and reads them with the ML
  Kit model of the app. `ReminderDeviceTest` goes from the offer on Home through the explanation to the question of
  Android, closes it with no answer, and turns reminders on through the settings of Android. While it waits for a
  window of Android, it closes a dialog of the system about another app, for example "Play Store keeps stopping". It
  changes the settings and starts the app again, runs the work of the alarm with the real change log, and checks the
  notification and a tap on it. It also checks that a restore removes an obsolete notification and keeps the schedule.
  `BackupDeviceTest` uses Android documents and the app's ZIP reader and writer. Only the file picker returns
  a test selection. The tests cover a safety copy, cancellation, damaged files, changes during review, and an
  edit on the receiving phone. Check the system file picker separately with sample data.

  `HouseholdTlsDeviceTest` checks Android Keystore and TLS on the emulator loopback interface.
  `HouseholdDeviceTest` checks the disclosure and permission flow. For the optional two-phone test, use
  two fresh disposable emulators on one isolated Wi-Fi subnet. Set the instrumentation argument
  `householdPhone` to `first` on one and `second` on the other. Follow the pairing steps on both screens.
  The tests combine soup and carrots, pause sync and split the same six cups of soup on each phone.
  Wait for both splits. Tap **Resume sync** on both phones. The tests check the conflict and unpair.
  For the second check, use `-e householdCase edits` on both phones. The tests combine a note, an opening
  and two uses. They check the Undo offer, then check that a cancelled use has no effect on either phone.
  To check a decision, use the same case on both phones. Use `-e householdCase resolve` for two splits,
  `-e householdCase finish` for the last six cups, or `-e householdCase barcode` for two foods with the
  same barcode. Resume sync after the offline changes. The tests select the same result on both phones,
  go back to check it and confirm. They then check both files.

  Use a disposable emulator with a new installation. The tests replace the debug inventory and photos.
  The first reminder test needs an installation with no notification permission. Android stops the test if it
  removes this permission. Gradle removes the debug app and its data after the tests.

  ```sh
  ./gradlew :app:connectedDebugAndroidTest
  ```

## Sample of the debug build

To see the screens with food in each freshness, the debug build can replace its change log with a sample. The
release build does not have the sample and ignores the request. The screens show that the food is a sample.

```sh
adb shell am start -S -n com.cvke.fridge.debug/com.cvke.fridge.MainActivity --es inventory sample
adb shell am start -S -n com.cvke.fridge.debug/com.cvke.fridge.MainActivity --es inventory empty
```

`-S` stops the app before the start. Without it, Android does not give the request to an app that is open.

Each date of the sample is a number of days from today, so the app calculates the days left as for real food. The
sample also has a history of the last five weeks: food that was used and thrown away, and five foods that the person
had before and has none of now. It has no photos: the photos stay on the phone. Some products of the sample have a
food of the table of foods, one batch of the milk has a use-by date, and the orange juice is opened, so the screens
show opened food, the date type, and the later-date offer.

## Project structure

```text
core/src/main/kotlin/com/cvke/fridge/core/   Product rules in pure Kotlin, with no Android dependency
core/src/test/kotlin/com/cvke/fridge/core/   Unit tests, and the tests that run the vectors of spec/
spec/                                         Copy of the shared specification (rules, vectors, food table)
spec.ref                                      The commit of cvkefridge from which spec/ comes
scripts/update-spec.py                        Updates or checks the copy in spec/
app/src/main/java/com/cvke/fridge/
  MainActivity.kt                             The only activity, with edge-to-edge display
  FridgeApplication.kt                        The objects that live as long as the app
  backup/                                     The local ZIP file, the file picker and the checks before a restore
  data/                                       The change log, the identifier of the phone, and the HTTPS client
  household/                                  Local Wi-Fi pairing, TLS and inventory checks for two phones
  history/                                    The list and the summary of the history, in plain Kotlin
  inventory/                                  The actions, the forms, "Add again", and their checks, in plain Kotlin
  lookup/                                     Barcodes, GS1 data, the product lookup, its cache, and the values of a scan
  photo/                                      The product photos: the picker, the file rules, the store, and the loader
  reminder/                                   The daily reminder: its rules, its settings, the alarm, and the notification
  scan/                                       The camera, the barcode reader, and the text recogniser of the scanners
  ui/                                         The screens, the back stack, and the view model
  ui/theme/                                   The colour scheme, the theme, and the brand parts of the design system
```

Each file in `:core` has a file of the same name in the `CVKEFridgeCore` Swift package of cvkefridge-ios, with the same
behaviour and the same test cases.

## Shared specification

The folder `spec/` is a copy of the shared specification in the
[cvkefridge](https://github.com/Glebenator/cvkefridge) repository. It has the core rules (`rules.md`), the test
vectors, and the table of foods. The file `spec.ref` names the commit from which the copy comes. CI checks that the
copy is equal to that commit. To get a new version, run `python scripts/update-spec.py <commit>`. Never edit `spec/`
by hand. To change a rule, change it in the cvkefridge repository first.

## Documents

- The product documents (plan, glossary, and decisions) are in the
  [cvkefridge](https://github.com/Glebenator/cvkefridge) repository.
- [AGENTS.md](AGENTS.md): the rules for work on this app.

Report a problem or a request in [GitHub Issues](https://github.com/Glebenator/cvkefridge-android/issues).
