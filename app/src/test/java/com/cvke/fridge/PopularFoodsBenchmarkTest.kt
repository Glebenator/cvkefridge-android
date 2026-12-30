package com.cvke.fridge

import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.inventory.FoodSuggestions
import com.cvke.fridge.inventory.Suggestion
import com.cvke.fridge.lookup.FoodChoice
import com.cvke.fridge.lookup.FoodMatch
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** A measurement, not a check. Not for the repository. It runs only when BENCH_DIR is set. */
class PopularFoodsBenchmarkTest {
    @Test
    fun measure() {
        val dir = System.getenv("BENCH_DIR")
        assumeTrue(dir != null)
        val table = FoodTable.decode(File(System.getenv("BENCH_TABLE")).readText())
        val names = table.foods.associate { it.id to (it.name + (it.subtitle?.let { s -> " ($s)" } ?: "")) }
        fun shown(ids: List<String>) = ids.joinToString(" | ") { "$it ${names[it]}" }
        val out = StringBuilder()
        val counts = sortedMapOf<String, Int>()
        val listed = StringBuilder()
        fun count(key: String) { counts[key] = (counts[key] ?: 0) + 1 }

        var typedWithRow = 0
        File(dir, "bench-typed.tsv").readLines(Charsets.UTF_8).filter { it.isNotBlank() }.forEach { line ->
            val (input, flag, ids) = line.split('\t')
            val ok = ids.split(',').filter { it.isNotEmpty() }.toSet()
            val list = FoodSuggestions.find(input, emptyList(), table).mapNotNull { (it as? Suggestion.OfFood)?.food?.id }
            val choice = FoodSuggestions.ofName(input, table)
            val auto = choice.food?.id
            val row = choice.forms.map { it.id }
            val result = when {
                auto != null && auto !in ok -> "WRONG_AUTO"
                flag == "missing" -> if (list.isEmpty()) "missing_none" else "missing_offers_other"
                list.isEmpty() -> "none"
                list.first() in ok -> "ok_top1"
                list.any { it in ok } -> "ok_in_list"
                else -> "wrong_list"
            }
            count("typed $result")
            if (row.isNotEmpty()) {
                typedWithRow++
                count(if (row.any { it in ok }) "typed row_has_ok" else "typed row_miss")
            }
            if (result == "WRONG_AUTO") listed.append("typed WRONG_AUTO\t$input\t$auto ${names[auto]}\twant=$ids\n")
            if (row.isNotEmpty() && row.none { it in ok }) listed.append("typed row_miss\t$input\t${shown(row)}\twant=$ids\n")
            out.append("typed\t$input\t$flag\t$result\tauto=${auto ?: "-"}\trow=${shown(row).ifEmpty { "-" }}\t${shown(list)}\twant=$ids\n")
        }
        File(dir, "bench-scanned.tsv").readLines(Charsets.UTF_8).filter { it.isNotBlank() }.forEach { line ->
            val parts = line.split('\t')
            val (name, flag, ids) = parts
            val tags = parts.getOrElse(3) { "" }.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val ok = ids.split(',').filter { it.isNotEmpty() }.toSet()
            val choice = FoodMatch.find(name, tags, table)
            val (result, gave) = when (choice) {
                is FoodChoice.One -> (if (choice.food.id in ok) "ok" else "WRONG") to shown(listOf(choice.food.id))
                is FoodChoice.Forms -> (if (choice.foods.any { it.id in ok }) "ok_choice" else "choice_miss") to "forms: " + shown(choice.foods.map { it.id })
                FoodChoice.None -> (if (flag == "ambiguous") "ok_ambiguous_none" else "none") to "-"
            }
            count("scan $result")
            if (result == "none") count(if (tags.isEmpty()) "scan none (no tags)" else if (flag == "missing") "scan none (missing)" else "scan none (tags)")
            if (result == "WRONG" || result == "choice_miss") listed.append("scan $result\t$name\t$gave\t${tags.joinToString(",")}\twant=$ids\n")
            out.append("scan\t$name\t$flag\t$result\t$gave\t${tags.joinToString(",")}\twant=$ids\n")
        }
        // The fixed cases of review 4 with the new table. The table is not in the checkout, so they are not unit tests.
        val checked = StringBuilder()
        var checksOk = 0
        newTableChecks.lines().filter { it.isNotBlank() }.forEach { line ->
            val (name, tagText, expected) = line.split('|').map { it.trim() }
            val tags = tagText.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val actual = when (val choice = FoodMatch.find(name, tags, table)) {
                is FoodChoice.One -> "one " + choice.food.id
                is FoodChoice.Forms -> "list " + choice.foods.joinToString(" ") { it.id }
                FoodChoice.None -> "none"
            }
            if (actual == expected) checksOk++ else checked.append("check\t$name\t${tags.joinToString(",")}\twant=$expected\tgot=$actual\n")
        }
        val scansByItself = counts["scan ok"] ?: 0
        val listsOfOne = out.lines().count { it.startsWith("scan\t") && "\tok_choice\tforms: " in it && " | " !in it.substringAfter("forms: ").substringBefore("\t") }
        val auto = (counts["scan ok"] ?: 0) + (counts["scan ok_ambiguous_none"] ?: 0)
        val byChoice = counts["scan ok_choice"] ?: 0
        val scans = counts.filterKeys { it.startsWith("scan ") && "(" !in it }.values.sum()
        val typed = counts.filterKeys { it.startsWith("typed ") && "row_" !in it }.values.sum()
        val summary = buildString {
            counts.forEach { (key, value) -> append("$key\t$value\n") }
            append("\ntyped handled (ok_top1)\t${counts["typed ok_top1"] ?: 0} of $typed\n")
            append("typed names that also show the row of forms\t$typedWithRow\n")
            append("scans handled automatically (ok + ok_ambiguous_none)\t$auto of $scans\n")
            append("scans handled by a choice (ok_choice)\t$byChoice of $scans\n")
            append("scans handled in total\t${auto + byChoice} of $scans\n")
            append("scans with a food by itself\t$scansByItself; lists of one food among the lists\t$listsOfOne\n")
            append("\nEach choice_miss, WRONG, WRONG_AUTO, and row_miss entry:\n")
            append(listed.ifEmpty { "(none)\n" })
            append("\nFixed cases of review 4 with the new table\t$checksOk ok\n")
            append(checked.ifEmpty { "(each case has the wanted result)\n" })
        }
        File(dir, "bench-result.tsv").writeText(out.toString())
        File(dir, "bench-summary.txt").writeText(summary)
    }

    /** A product name, its tags, and the wanted result: "one" and a food, "list" and its foods, or "none". */
    private val newTableChecks = """
        Eggs, shell removed | en:eggs | list fk-22 fk-23
        Shell-less Eggs | en:eggs | list fk-22 fk-23
        White Eggs | en:eggs | list fk-21 fk-22 fk-23
        Large White Eggs | en:eggs | list fk-21 fk-22 fk-23
        Egg Whites | en:eggs | one fk-22
        Leftover chicken meat | en:meats,en:chickens | none
        Leftover chicken breast | en:meats,en:chickens,en:chicken-breasts | none
        Tuna Pouch | en:fishes,en:tunas,en:canned-foods | one fk-617
        Tuna Packet | en:fishes,en:tunas,en:canned-foods | one fk-617
        Canned Tuna in a Pouch | en:fishes,en:tunas,en:canned-foods | none
        Canned Tuna | en:fishes,en:tunas,en:canned-foods | one fk-618
        Pizza without freezing | en:meals,en:pizzas,en:frozen-foods | none
        Uncooked Canned Chicken | en:meats,en:chickens,en:canned-foods | none
        Chilled Powdered Milk | en:dairies,en:milks | none
        Reconstituted Milk Powder | en:dairies,en:milks | none
        Milk Powder | en:dairies,en:milks | one fk-465
        Bone-in Chicken Breasts | en:meats,en:chicken-breasts | one fk-116
        Boneless Chicken Breasts | en:meats,en:chicken-breasts | one fk-117
        Chicken Breasts in Tomato Sauce | en:meats,en:chicken-breasts | none
        Chicken Breasts in Brine | en:meats,en:chicken-breasts | list fk-116 fk-117
        Tomato soup | en:meats,en:hot-dogs | none
        Hot Dogs | en:meats,en:hot-dogs | one fk-98
        Wiener Würstchen | en:meats,en:hot-dogs | list fk-98
        Würstchen XXL | en:meats,en:hot-dogs | list fk-98
        Wiener Würstchen Tomato Soup | en:meats,en:hot-dogs | none
        Wiener Würstchen with Tomato Soup | en:meats,en:hot-dogs | none
        Hot Dogs | en:meats,en:hot-dogs,en:seitan-products | none
        Hot Dogs | en:meats,en:hot-dogs,en:tofu-based-products | none
        Onion Rings | en:vegetables,en:onions | none
        Chicken Kiev | en:meats,en:chickens | none
        Chicken Mozzarella Bake | en:meats,en:chickens | none
        Rice with frozen vegetables | en:cereals-and-their-products,en:rices | none
        Pizza Mozzarella | en:meals,en:pizzas,en:frozen-pizzas | one fk-571
        Garden Peas |  | list fk-273
        Garden Peas | en:vegetables,en:peas | one fk-273
        Ready-to-Eat Lentils | en:legumes-and-their-products,en:lentils | none
        Lentils in Brine | en:legumes-and-their-products,en:lentils | none
        Lentils in Brine | en:legumes-and-their-products,en:lentils,en:dried-lentils | none
        Green Lentils | en:legumes-and-their-products,en:lentils | list fk-334
        Dried Lentils | en:legumes-and-their-products,en:lentils | one fk-334
        Ground Almonds | en:nuts,en:almonds | none
        Milano Salami Slices | en:meats,en:salamis | one fk-516
        Pizza Margherita | en:meals,en:pizzas | none
        Pizza Margherita | en:meals,en:pizzas,en:frozen-pizzas | list fk-571
        Ice Tea Peach | en:beverages,en:iced-teas | none
        Peach Ice Tea | en:beverages,en:iced-teas | list cf-4
        Hummus | en:meals,en:hummus | list fk-181 fk-183
        Frische Vollmilch 3,5% Fett | en:dairies,en:milks,en:whole-milks | list fk-27
        Vollmilch 3,5% Fett | en:dairies,en:milks,en:whole-milks | none
        Lait Demi-Écrémé UHT | en:dairies,en:milks,en:uht-milks,en:semi-skimmed-milks | list fk-644
        Chocolate Milk | en:snacks,en:sweet-snacks,en:chocolates | none
    """.trimIndent()
}
