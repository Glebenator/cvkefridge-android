package com.cvke.fridge

import com.cvke.fridge.core.AfterDateClass
import com.cvke.fridge.core.BeforeDateTips
import com.cvke.fridge.core.CalendarDate
import com.cvke.fridge.core.Category
import com.cvke.fridge.core.Food
import com.cvke.fridge.core.FoodTable
import com.cvke.fridge.core.StorageArea
import com.cvke.fridge.core.StorageHints
import com.cvke.fridge.core.StorageKind
import com.cvke.fridge.inventory.AddFoodForm
import com.cvke.fridge.inventory.FoodSuggestions
import com.cvke.fridge.inventory.KeepTime
import com.cvke.fridge.inventory.Names
import com.cvke.fridge.inventory.StorageAdvices
import com.cvke.fridge.inventory.StorageTexts
import com.cvke.fridge.inventory.Suggestion
import com.cvke.fridge.lookup.FoodMatch
import com.cvke.fridge.lookup.LookedUpProduct
import com.cvke.fridge.lookup.PackQuantity
import com.cvke.fridge.lookup.ProductCategories
import com.cvke.fridge.lookup.ProductNames
import com.cvke.fridge.lookup.ScannedFoods
import java.io.File
import org.junit.Test

/**
 * Temporary audit harness that exercises the real production matching, form, estimate, storage-advice,
 * and barcode-mapping paths against a large corpus of real-world food inputs and against all 661 foods
 * in `spec/foods.json`.
 */
class FoodCorpusAuditTest {

    private val repoRoot = File("..").canonicalFile
    private val foods = FoodTable.decode(File(repoRoot, "spec/foods.json").readText())
    private val hints = StorageHints.decode(File(repoRoot, "spec/storage-hints.json").readText())
    private val beforeTips = BeforeDateTips.decode(File(repoRoot, "spec/before-date-tips.json").readText())
    private val today = checkNotNull(CalendarDate.parse("2026-11-18"))
    private val areas = listOf(
        StorageArea("fridge", "Fridge", StorageKind.FRIDGE, fixed = true),
        StorageArea("freezer", "Freezer", StorageKind.FREEZER, fixed = true),
        StorageArea("pantry", "Pantry", StorageKind.PANTRY, fixed = false),
    )

    private data class TypedCase(
        val group: String,
        val input: String,
        val expectedNote: String = "",
    )

    private data class ScannedCase(
        val group: String,
        val name: String,
        val brands: String?,
        val quantity: String?,
        val categories: List<String>,
        val storageText: String? = null,
        val expectedNote: String = "",
    )

    private fun typedCorpus(): List<TypedCase> = buildList {
        fun addAll(group: String, vararg items: String) = items.forEach { add(TypedCase(group, it)) }

        // 1. Everyday Dairy & Eggs
        addAll(
            "dairy",
            "milk", "Milk", "MILK", "whole milk", "semi-skimmed milk", "skimmed milk", "skim milk",
            "2% milk", "uht milk", "lactose free milk", "lactose-free milk", "chocolate milk",
            "butter", "salted butter", "unsalted butter", "margarine",
            "cheese", "cheddar", "parmesan", "mozzarella", "brie", "camembert", "feta", "gouda",
            "emmental", "halloumi", "mascarpone", "ricotta", "cottage cheese", "cream cheese",
            "grated parmesan", "grated cheese", "sliced cheese", "goat cheese", "blue cheese",
            "gorgonzola", "provolone", "gruyere", "manchego", "paneer", "string cheese",
            "cream", "heavy cream", "double cream", "single cream", "whipping cream",
            "sour cream", "crème fraîche", "creme fraiche", "clotted cream",
            "yogurt", "yoghurt", "greek yogurt", "greek yoghurt", "skyr", "kefir", "buttermilk",
            "egg", "eggs", "free range eggs", "boiled eggs", "hard boiled eggs", "egg whites",
            "egg yolks", "custard", "pudding", "condensed milk", "evaporated milk", "powdered milk",
        )

        // 2. Meat, Poultry & Deli
        addAll(
            "meat",
            "chicken", "whole chicken", "chicken breast", "chicken breasts", "chicken thighs",
            "chicken legs", "chicken wings", "drumsticks", "ground chicken", "chicken mince",
            "roast chicken", "rotisserie chicken", "chicken nuggets",
            "turkey", "turkey breast", "ground turkey", "turkey mince", "deli turkey",
            "duck", "duck breast", "goose", "quail",
            "beef", "steak", "ribeye", "sirloin", "ground beef", "beef mince", "mince",
            "minced beef", "stewing beef", "brisket", "beef ribs", "hamburger", "burger patties",
            "pork", "pork chops", "pork tenderloin", "pork belly", "pork shoulder", "pork mince", "ground pork",
            "lamb", "lamb chops", "lamb leg", "lamb mince", "veal", "venison", "rabbit", "bison", "goat",
            "bacon", "streaky bacon", "back bacon", "turkey bacon", "pancetta",
            "ham", "sliced ham", "deli ham", "prosciutto", "salami", "pepperoni", "chorizo",
            "pastrami", "mortadella", "bologna", "sausages", "sausage", "bratwurst", "kielbasa",
            "hot dog", "hot dogs", "frankfurters", "meatballs", "liver", "pâté", "pate",
            "corned beef", "cold cuts", "deli meat", "beef jerky", "jerky",
        )

        // 3. Fish & Seafood
        addAll(
            "fish",
            "fish", "salmon", "salmon fillet", "smoked salmon", "cod", "haddock",
            "tuna", "fresh tuna", "canned tuna", "tinned tuna", "mackerel", "trout",
            "sardines", "anchovies", "herring", "sea bass", "seabass", "tilapia", "halibut",
            "pollock", "sole", "swordfish", "prawns", "shrimp", "king prawns", "crab",
            "lobster", "mussels", "clams", "oysters", "scallops", "squid", "calamari",
            "octopus", "fish fingers", "fish sticks", "surimi", "caviar", "white fish",
        )

        // 4. Produce: Fruits
        addAll(
            "fruit",
            "apple", "apples", "banana", "bananas", "orange", "oranges", "lemon", "lemons",
            "lime", "limes", "grapefruit", "mandarin", "clementine", "tangerine",
            "strawberry", "strawberries", "raspberry", "raspberries", "blueberry", "blueberries",
            "blackberry", "blackberries", "cherry", "cherries", "grape", "grapes",
            "watermelon", "melon", "cantaloupe", "honeydew", "peach", "peaches",
            "nectarine", "plum", "plums", "apricot", "apricots", "pear", "pears",
            "mango", "mangoes", "pineapple", "kiwi", "kiwifruit", "avocado", "avocados",
            "pomegranate", "fig", "figs", "date", "dates", "coconut", "papaya",
            "passion fruit", "passionfruit", "lychee", "dragon fruit", "persimmon",
            "quince", "rhubarb", "cranberries", "plantain", "plantains", "guava",
            "fruit", "cut fruit", "fruit salad", "berries", "dried fruit", "raisins", "prunes",
        )

        // 5. Produce: Vegetables & Herbs
        addAll(
            "veg",
            "tomato", "tomatoes", "cherry tomatoes", "potato", "potatoes", "sweet potato",
            "onion", "onions", "red onion", "spring onion", "spring onions", "green onions",
            "scallions", "shallots", "garlic", "ginger", "carrot", "carrots", "baby carrots",
            "parsnip", "broccoli", "broccolini", "cauliflower", "cabbage", "red cabbage",
            "brussels sprouts", "kale", "spinach", "baby spinach", "lettuce", "iceberg lettuce",
            "romaine", "arugula", "rocket", "mixed salad", "bagged salad", "salad leaves",
            "cucumber", "cucumbers", "zucchini", "courgette", "eggplant", "aubergine",
            "bell pepper", "pepper", "peppers", "red pepper", "green pepper", "capsicum",
            "chili", "chilli", "jalapeño", "jalapeno", "mushroom", "mushrooms", "celery",
            "celeriac", "leek", "leeks", "asparagus", "green beans", "peas", "snow peas",
            "sugar snap peas", "corn", "sweetcorn", "corn on the cob", "pumpkin",
            "butternut squash", "squash", "beetroot", "beets", "radish", "radishes",
            "turnip", "swede", "bok choy", "pak choi", "okra", "artichoke", "fennel",
            "swiss chard", "bean sprouts", "mung bean sprouts", "edamame", "watercress",
            "coriander", "cilantro", "parsley", "basil", "mint", "rosemary", "thyme",
            "oregano", "dill", "chives", "sage", "fresh herbs", "vegetables", "mixed vegetables",
        )

        // 6. Bakery & Bread
        addAll(
            "bakery",
            "bread", "white bread", "whole wheat bread", "wholemeal bread", "sourdough",
            "sourdough bread", "rye bread", "baguette", "ciabatta", "brioche", "rolls",
            "bread rolls", "buns", "burger buns", "bagel", "bagels", "pita", "pitta",
            "naan", "flatbread", "tortilla", "tortillas", "wraps", "croissant", "croissants",
            "muffin", "muffins", "doughnut", "donut", "cake", "cheesecake", "pastry",
            "puff pastry", "pie", "apple pie", "quiche", "cookies", "biscuits", "crackers",
            "croutons", "pancakes", "waffles", "cinnamon rolls", "pizza dough", "garlic bread",
        )

        // 7. Leftovers & Cooked Dishes
        addAll(
            "leftovers",
            "leftovers", "leftover pizza", "leftover pasta", "leftover rice",
            "leftover chicken curry", "leftover soup", "cooked chicken", "cooked rice",
            "cooked pasta", "soup", "chicken soup", "vegetable soup", "tomato soup",
            "stew", "beef stew", "chili", "chilli con carne", "curry", "chicken curry",
            "lasagna", "lasagne", "casserole", "bolognese", "stir fry", "fried rice",
            "pizza", "sandwich", "coleslaw", "potato salad", "egg salad", "hummus",
            "guacamole", "takeaway", "takeout", "mac and cheese", "mashed potatoes",
        )

        // 8. Condiments, Sauces & Spreads
        addAll(
            "condiments",
            "ketchup", "tomato ketchup", "mustard", "dijon mustard", "mayonnaise", "mayo",
            "soy sauce", "soya sauce", "hot sauce", "sriracha", "tabasco", "barbecue sauce",
            "bbq sauce", "worcestershire sauce", "fish sauce", "oyster sauce", "hoisin sauce",
            "teriyaki sauce", "sweet chili sauce", "pesto", "pasta sauce", "marinara",
            "tomato sauce", "tomato paste", "passata", "salsa", "chutney", "relish",
            "pickles", "gherkins", "olives", "capers", "vinegar", "balsamic vinegar",
            "apple cider vinegar", "rice vinegar", "salad dressing", "ranch dressing",
            "vinaigrette", "peanut butter", "almond butter", "cashew butter", "tahini",
            "jam", "strawberry jam", "marmalade", "honey", "maple syrup", "chocolate spread",
            "hazelnut spread", "marmite", "vegemite", "aioli", "curry paste", "gravy",
            "tartar sauce", "tzatziki", "harissa", "gochujang", "chimichurri",
        )

        // 9. Drinks & Beverages
        addAll(
            "drinks",
            "water", "sparkling water", "orange juice", "apple juice", "juice", "oj",
            "lemonade", "cola", "soda", "coke", "iced tea", "coffee", "coffee beans",
            "ground coffee", "instant coffee", "espresso", "tea", "green tea", "black tea",
            "herbal tea", "matcha", "beer", "lager", "ale", "cider", "wine", "red wine",
            "white wine", "rose wine", "prosecco", "champagne", "vodka", "whiskey", "whisky",
            "gin", "rum", "kombucha", "coconut water", "smoothie", "energy drink",
            "oat milk", "almond milk", "soy milk", "soya milk", "rice milk", "coconut milk",
            "hot chocolate", "almond drink", "oat drink",
        )

        // 10. Frozen Foods
        addAll(
            "frozen",
            "ice cream", "gelato", "sorbet", "popsicle", "ice lolly", "frozen pizza",
            "frozen peas", "frozen spinach", "frozen berries", "frozen fruit",
            "frozen vegetables", "frozen veg", "frozen fries", "french fries", "oven chips",
            "frozen dumplings", "frozen edamame", "frozen broccoli", "frozen chicken",
            "frozen fish", "hash browns",
        )

        // 11. Canned, Dry Goods, Grains & Baking
        addAll(
            "pantry",
            "pasta", "spaghetti", "penne", "macaroni", "noodles", "ramen", "egg noodles",
            "rice", "basmati rice", "jasmine rice", "brown rice", "quinoa", "couscous",
            "bulgur", "barley", "buckwheat", "oats", "rolled oats", "oatmeal", "porridge",
            "cereal", "cornflakes", "granola", "muesli", "lentils", "red lentils",
            "chickpeas", "black beans", "kidney beans", "baked beans", "canned beans",
            "canned tomatoes", "tinned tomatoes", "canned corn", "canned soup", "stock cube",
            "chicken stock", "vegetable stock", "beef stock", "broth",
            "flour", "plain flour", "all purpose flour", "bread flour", "whole wheat flour",
            "cornstarch", "cornflour", "sugar", "brown sugar", "caster sugar", "icing sugar",
            "salt", "sea salt", "black pepper", "paprika", "smoked paprika", "cumin",
            "cinnamon", "turmeric", "garam masala", "curry powder", "garlic powder",
            "onion powder", "nutmeg", "baking powder", "baking soda", "bicarbonate of soda",
            "yeast", "vanilla extract", "olive oil", "vegetable oil", "sunflower oil",
            "canola oil", "rapeseed oil", "sesame oil", "coconut oil", "avocado oil", "ghee",
            "cocoa", "cocoa powder", "chocolate", "dark chocolate", "milk chocolate",
            "white chocolate", "nuts", "mixed nuts", "almonds", "walnuts", "cashews",
            "peanuts", "pistachios", "pine nuts", "hazelnuts", "sunflower seeds", "chia seeds",
            "flaxseed", "sesame seeds", "potato chips", "crisps", "tortilla chips",
            "popcorn", "pretzels", "granola bar", "protein bar", "breadcrumbs", "panko",
        )

        // 12. World Cuisines & Regional Names
        addAll(
            "world",
            "paneer", "kimchi", "tvorog", "kefir", "plantain", "tofu", "silken tofu",
            "labneh", "miso", "miso paste", "tortillas", "pierogi", "natto", "ghee",
            "tahini", "tempeh", "seitan", "halloumi", "falafel", "baklava", "gnocchi",
            "risotto", "polenta", "udon", "soba", "dashi", "mirin", "sake", "za'atar",
            "sumac", "masa harina", "queso fresco", "dulce de leche", "empanada",
            "samosa", "dosa", "chapati", "paratha", "biryani", "pho", "bao",
            "sauerkraut", "borscht", "pelmeni", "smetana", "kasha", "quark", "bryndza",
            "kiełbasa", "ramen noodles", "dumplings", "gyoza", "dim sum", "kimchi",
            "currywurst", "schnitzel", "tiramisu", "panna cotta", "burrata", "stracciatella",
            "nduja", "guanciale", "speck", "jamón", "manchego", "pad thai", "rendang",
        )

        // 13. Baby Food, Pet Food, Plant-Based Substitutes
        addAll(
            "special",
            "baby food", "baby puree", "infant formula", "formula", "baby formula",
            "baby cereal", "cat food", "dog food", "pet food", "wet cat food",
            "dry dog food", "vegan cheese", "vegan butter", "vegan mayo", "plant-based burger",
            "veggie burger", "oat yogurt", "soy yogurt", "coconut yogurt", "textured soy protein",
            "nutritional yeast", "plant milk", "meatless meatballs",
        )

        // 14. Typos
        addAll(
            "typos",
            "brocoli", "yoghurt", "chiken", "strawbery", "tomatos", "potatos", "avacado",
            "cheeze", "spagetti", "mozarella", "cinamon", "bananna", "cucmber", "mlik",
            "bred", "sausge", "salmn", "zucini", "aubergin", "penut butter", "creem cheese",
            "chiken breast", "bluberry", "rasberry", "caulifower", "mushrom", "onoin",
            "garlc", "lemo", "oragne", "appel", "cheder", "parmesian", "hummous", "humus",
        )

        // 15. Partial Words
        addAll(
            "partial",
            "ch", "mi", "eg", "br", "po", "to", "sa", "ca", "ba", "ap", "pe",
            "che", "chi", "tom", "pot", "bro", "yog", "sal", "str", "avo", "ban", "pas", "but", "cre",
        )

        // 16. Brands
        addAll(
            "brands",
            "Philadelphia", "Oatly", "Nutella", "Heinz ketchup", "Kerrygold", "Fage",
            "Alpro", "Lurpak", "Hellmann's", "Tabasco", "Yakult", "Actimel", "Boursin",
            "Babybel", "Quorn", "Beyond Meat", "Barilla", "Coca-Cola", "Pepsi", "Nescafe",
            "Spam", "Marmite", "Biscoff", "Oreo", "Pringles", "Cheerios", "Weetabix",
            "Tropicana", "Innocent smoothie", "Ben & Jerry's", "Haagen-Dazs",
        )

        // 17. Quantities in Name
        addAll(
            "quantities",
            "2 l milk", "1L milk", "2l whole milk", "eggs x12", "6 eggs", "12 eggs",
            "500g chicken breast", "1kg potatoes", "250g butter", "2 avocados", "3 bananas",
            "1/2 cabbage", "400g canned tomatoes", "200ml cream", "1 bunch coriander",
            "2x yogurt", "500 g minced beef",
        )

        // 18. Descriptive Names
        addAll(
            "descriptive",
            "leftover chicken curry", "half an onion", "opened jar of pesto", "half a lemon",
            "remaining tomato sauce", "fresh salmon fillet", "organic whole milk",
            "sliced cheddar cheese", "homemade vegetable soup", "bag of spinach",
            "box of strawberries", "pack of bacon", "cooked chicken breast",
            "raw chicken thighs", "chopped garlic", "grated parmesan", "half avocado",
            "opened bottle of red wine", "leftover roast beef", "freshly squeezed orange juice",
            "unsalted butter block", "smoked streaky bacon", "organic free range eggs",
        )

        // 19. Non-English Names
        addAll(
            "non_english_de",
            "Milch", "Käse", "Brot", "Eier", "Hähnchen", "Äpfel", "Kartoffeln",
            "Tomaten", "Joghurt", "Quark", "Bratwurst", "Sauerkraut", "Wurst", "Sahne",
        )
        addAll(
            "non_english_ru",
            "молоко", "сыр", "хлеб", "яйца", "курица", "творог", "кефир",
            "сметана", "масло", "картошка", "яблоки", "колбаса",
        )
        addAll(
            "non_english_es",
            "leche", "queso", "pan", "huevos", "pollo", "tomates", "aguacate",
            "manzanas", "yogur", "arroz", "jamón",
        )
        addAll(
            "non_english_fr",
            "lait", "fromage", "pain", "œufs", "poulet", "beurre", "yaourt",
            "crème fraîche", "pâté", "éclair", "gruyère", "baguette", "croissant",
        )
        addAll(
            "non_english_pl",
            "mleko", "ser", "chleb", "jajka", "kurczak", "twaróg", "kiełbasa",
            "pierogi", "masło",
        )

        // 20. Diacritics, Punctuation, Emoji, Edge Cases
        addAll(
            "diacritics_emoji_edge",
            "crème fraîche", "jalapeño", "pâté", "éclair", "consommé", "aïoli", "café",
            "müsli", "piña", "mac & cheese", "half-and-half", "peanut-butter", "egg/milk",
            "🥛", "🥛 milk", "milk 🥛", "🍎 apple", "🥚🥚🥚", "🍕", "🧀 cheese", "🥑",
            "", " ", "a", "123", "...", "!!!", "   milk   ", "milk\t\nwhole",
            "egg plant", "pine apple", "water melon", "straw berry", "blue berry",
            "black berry", "ice-cream", "hot-dog",
        )

        // 21. Homonyms & Near Misses
        addAll(
            "homonyms",
            "butter", "peanut butter", "almond butter", "butternut squash", "buttermilk",
            "butter chicken", "butter lettuce", "cocoa butter",
            "cream", "ice cream", "cream cheese", "sour cream", "whipped cream", "heavy cream",
            "coconut cream", "coffee creamer", "cream of tartar",
            "pepper", "peppers", "black pepper", "bell pepper", "red pepper", "chili pepper",
            "cayenne pepper", "pepperoni", "peppermint",
            "date", "dates",
            "milk", "coconut milk", "almond milk", "oat milk", "soy milk", "milk chocolate",
            "hot dog", "egg plant", "egg noodles", "egg salad", "eggnog",
            "apple", "apple juice", "apple cider", "apple cider vinegar", "apple pie",
            "applesauce", "pineapple",
            "orange", "orange juice", "corn", "popcorn", "cornflakes", "cornstarch",
            "cornmeal", "corned beef", "sweetcorn",
            "ham", "hamburger", "graham crackers", "chamomile",
            "nut", "nuts", "nutmeg", "doughnut", "coconut", "peanut", "walnut", "hazelnut",
            "grape", "grapes", "grapefruit", "grapeseed oil",
            "cheese", "cheesecake", "cheese curds", "cottage cheese", "string cheese",
            "bean", "beans", "green beans", "baked beans", "coffee beans", "vanilla bean",
            "jelly beans", "bean sprouts",
            "fish", "fish sauce", "shellfish", "crayfish", "catfish",
            "sweet", "sweet potato", "sweetener", "sweet chili sauce",
            "dinners", "jars", "pouches", "base", "fruit", "vegetables", "greens",
        )
    }

    private fun scannedCorpus(): List<ScannedCase> = listOf(
        // Dairy & Plant Milks
        ScannedCase("dairy", "British Whole Milk", "Tesco", "2.272 L", listOf("en:dairies", "en:milks", "en:whole-milks"), "Keep refrigerated below 5°C", "fk-27 Milk"),
        ScannedCase("dairy", "Organic Semi-Skimmed Milk", "Yeo Valley", "1 L", listOf("en:dairies", "en:milks"), "Keep refrigerated 0°C to +4°C", "fk-27 Milk"),
        ScannedCase("dairy", "UHT Semi-Skimmed Milk", "Lactel", "1 L", listOf("en:dairies", "en:milks", "en:uht-milks"), "Store in a cool dry place. After opening keep refrigerated at +4°C", "fk-644 UHT Milk"),
        ScannedCase("dairy", "Lactose Free Milk", "Arla", "1 L", listOf("en:dairies", "en:milks", "en:lactose-free-milks"), "Keep refrigerated", "fk-543 Lactose-free milk"),
        ScannedCase("dairy", "Greek Style Natural Yoghurt", "Fage", "500 g", listOf("en:dairies", "en:fermented-foods", "en:fermented-milk-products", "en:yogurts"), "Keep refrigerated +2°C to +5°C", "fk-33 Yogurt (UK spelling yoghurt)"),
        ScannedCase("dairy", "Total 5% Greek Yogurt", "Fage", "500 g", listOf("en:dairies", "en:yogurts"), "Keep refrigerated", "fk-33 Yogurt"),
        ScannedCase("dairy", "Original Cream Cheese", "Philadelphia", "180 g", listOf("en:dairies", "en:cheeses", "en:cream-cheeses"), "Keep refrigerated", "fk-10 Cream cheese"),
        ScannedCase("dairy", "Philadelphia Original", "Philadelphia", "180 g", listOf("en:dairies", "en:cheeses", "en:cream-cheeses"), "Keep refrigerated", "Brand-only name"),
        ScannedCase("dairy", "Salted Spreadable Butter", "Lurpak", "400 g", listOf("en:dairies", "en:fats", "en:spreads", "en:butters"), "Keep refrigerated", "fk-1 Butter"),
        ScannedCase("dairy", "Mature Cheddar", "Cathedral City", "350 g", listOf("en:dairies", "en:cheeses", "en:cheddar-cheese"), "Keep refrigerated", "fk-3 Cheddar without word Cheese"),
        ScannedCase("dairy", "Mature Cheddar Cheese", "Cathedral City", "350 g", listOf("en:dairies", "en:cheeses", "en:cheddar-cheese"), "Keep refrigerated", "fk-3 Hard cheese"),
        ScannedCase("dairy", "Brie de Meaux", "Président", "200 g", listOf("en:dairies", "en:cheeses", "en:soft-cheeses"), "Keep between +2°C and +6°C", "fk-7 Soft cheese without word Cheese"),
        ScannedCase("dairy", "Parmigiano Reggiano Grated Cheese", "Galbani", "100 g", listOf("en:dairies", "en:cheeses", "en:parmesan"), "Keep refrigerated", "fk-4 Parmesan grated"),
        ScannedCase("dairy", "Fresh Mozzarella", "Galbani", "125 g", listOf("en:dairies", "en:cheeses", "en:mozzarella"), "Keep refrigerated", "fk-7 Soft cheese"),
        ScannedCase("dairy", "Free Range Large Eggs", "Clarence Court", "6 eggs", listOf("en:eggs", "en:chicken-eggs"), "Keep refrigerated after purchase", "fk-21 Eggs"),
        ScannedCase("dairy", "Natural Kefir Drink", "Biotiful", "500 ml", listOf("en:dairies", "en:fermented-milk-products", "en:kefir", "en:beverages"), "Keep refrigerated", "fk-25 Kefir"),
        ScannedCase("dairy", "Crème Fraîche", "Isigny Sainte-Mère", "200 ml", listOf("en:dairies", "en:creams", "en:cremes-fraiches"), "Keep refrigerated +2°C/+6°C", "fk-29 Sour cream / creme fraiche"),
        ScannedCase("dairy", "Double Cream", "Waitrose", "300 ml", listOf("en:dairies", "en:creams"), "Keep refrigerated", "fk-14 Heavy cream"),
        ScannedCase("dairy", "Skyr Natural", "Arla", "450 g", listOf("en:dairies", "en:fermented-milk-products", "en:yogurts"), "Keep refrigerated", "No skyr in table"),

        // Plant-based milks & proteins
        ScannedCase("plant", "Barista Edition Oat Drink", "Oatly", "1 L", listOf("en:plant-based-foods-and-beverages", "en:beverages", "en:plant-based-beverages", "en:milk-substitutes", "en:oat-milks"), "Store at room temperature. After opening keep refrigerated at max 8°C", "fk-408 Oat milk"),
        ScannedCase("plant", "Unsweetened Almond Milk", "Alpro", "1 L", listOf("en:plant-based-foods-and-beverages", "en:beverages", "en:plant-based-beverages", "en:milk-substitutes", "en:almond-milks"), "Store at ambient temperature. Once opened refrigerate", "fk-427 Almond milk (category mismatch!)"),
        ScannedCase("plant", "Organic Soya Milk", "Alpro", "1 L", listOf("en:plant-based-foods-and-beverages", "en:beverages", "en:plant-based-beverages", "en:milk-substitutes", "en:soy-milks"), null, "fk-421 Soy milk (category mismatch!)"),
        ScannedCase("plant", "Organic Soy Milk", "Silk", "1.89 L", listOf("en:beverages", "en:plant-based-beverages", "en:soy-milks"), "Keep refrigerated", "fk-421 Soy milk (category mismatch!)"),
        ScannedCase("plant", "Coconut Milk", "Blue Dragon", "400 ml", listOf("en:canned-foods", "en:plant-based-beverages", "en:coconut-milks"), "Store in a cool dry place", "fk-602 Canned coconut milk"),
        ScannedCase("plant", "Original Rice Milk", "Rice Dream", "1 L", listOf("en:beverages", "en:plant-based-beverages", "en:rice-milks"), null, "fk-428 Rice milk (category mismatch!)"),
        ScannedCase("plant", "Extra Firm Tofu", "Tofoo", "280 g", listOf("en:plant-based-foods", "en:tofu"), "Keep refrigerated", "fk-168 Tofu"),
        ScannedCase("plant", "Beyond Burger Plant-Based Patties", "Beyond Meat", "226 g", listOf("en:plant-based-foods", "en:meat-analogues", "en:vegetarian-patties"), "Keep refrigerated or frozen", "No food match"),

        // Meat & Fish
        ScannedCase("meat", "British Chicken Breast Fillets", "Sainsbury's", "650 g", listOf("en:meats-and-their-products", "en:meats", "en:poultries", "en:chickens", "en:chicken-breasts"), "Keep refrigerated 0°C to +4°C", "fk-117 Chicken breast vs fk-113 whole chicken!"),
        ScannedCase("meat", "5% Fat Beef Mince", "Tesco", "500 g", listOf("en:meats-and-their-products", "en:meats", "en:beef", "en:ground-beef"), "Keep refrigerated", "fk-43 Ground beef vs fk-34 Beef rib roast!"),
        ScannedCase("meat", "80/20 Ground Beef", "Kirkland", "1 kg", listOf("en:meats", "en:beef", "en:ground-beef"), "Keep refrigerated", "fk-43 Ground beef"),
        ScannedCase("meat", "Smoked Streaky Bacon", "Finnebrogue", "240 g", listOf("en:meats-and-their-products", "en:prepared-meats", "en:bacons"), "Keep refrigerated", "fk-79 Bacon"),
        ScannedCase("meat", "Honey Roast Sliced Ham", "Waitrose", "120 g", listOf("en:meats-and-their-products", "en:prepared-meats", "en:hams"), "Keep refrigerated", "fk-515 Deli ham vs fk-82 Canned ham!"),
        ScannedCase("meat", "Pork Sausages", "Richmond", "454 g", listOf("en:meats-and-their-products", "en:prepared-meats", "en:sausages"), "Keep refrigerated", "fk-102 Sausage"),
        ScannedCase("meat", "Fresh Atlantic Salmon Fillets", "M&S", "240 g", listOf("en:seafood", "en:fishes", "en:fatty-fishes", "en:salmons"), "Keep refrigerated 0°C to +2°C", "fk-146 Fatty fish"),
        ScannedCase("meat", "Scottish Smoked Salmon", "Loch Fyne", "100 g", listOf("en:seafood", "en:fishes", "en:smoked-fishes", "en:smoked-salmons"), "Keep refrigerated", "fk-167 Smoked fish"),
        ScannedCase("meat", "Tuna Chunks in Brine", "John West", "145 g", listOf("en:canned-foods", "en:seafood", "en:fishes", "en:canned-fishes", "en:tunas"), "Store in a cool dry place", "fk-618 Canned tuna"),
        ScannedCase("meat", "Pepperoni Slices", "Gusto", "100 g", listOf("en:meats-and-their-products", "en:prepared-meats", "en:pepperoni"), "Keep refrigerated", "fk-104 Sausage pepperoni"),
        ScannedCase("meat", "Prosciutto di Parma", "Negroni", "70 g", listOf("en:meats-and-their-products", "en:prepared-meats", "en:hams", "en:prosciutto"), "Keep refrigerated +4°C", "fk-675 Prosciutto"),

        // Bakery
        ScannedCase("bakery", "Soft White Sliced Bread", "Hovis", "800 g", listOf("en:plant-based-foods", "en:cereals-and-their-products", "en:breads", "en:white-breads"), "Store in a cool dry place", "fk-195 Commercial bread vs fk-574 Homemade bread!"),
        ScannedCase("bakery", "Whole Wheat Bread", "Dave's Killer Bread", "765 g", listOf("en:breads", "en:wholemeal-breads"), null, "fk-461 Commercial vs fk-460 Homemade!"),
        ScannedCase("bakery", "Soft Flour Tortillas", "Old El Paso", "326 g", listOf("en:cereals-and-their-products", "en:breads", "en:flatbreads", "en:tortillas"), null, "fk-196 Flour tortillas"),
        ScannedCase("bakery", "All Butter Croissants", "St Pierre", "240 g", listOf("en:snacks", "en:sweet-snacks", "en:viennoiseries", "en:croissants"), null, "No croissant in table"),
        ScannedCase("bakery", "Plain Bagels", "New York Bakery", "450 g", listOf("en:breads", "en:bagels"), null, "fk-449 Bagel"),
        ScannedCase("bakery", "Chocolate Chip Cookies", "Maryland", "200 g", listOf("en:snacks", "en:sweet-snacks", "en:biscuits-and-cakes", "en:cookies"), null, "fk-199/200 Cookies"),

        // Produce & Frozen
        ScannedCase("produce", "Organic Baby Carrots", "Bolthouse Farms", "454 g", listOf("en:plant-based-foods", "en:vegetables", "en:carrots"), "Keep refrigerated", "fk-491 Baby carrots"),
        ScannedCase("produce", "Organic Carrots", "Tesco", "1 kg", listOf("en:plant-based-foods", "en:vegetables", "en:carrots"), null, "fk-279 Carrots, parsnips (fails!)"),
        ScannedCase("produce", "British Strawberries", "M&S", "400 g", listOf("en:fruits", "en:berries", "en:strawberries"), "Keep refrigerated", "fk-481 Strawberries"),
        ScannedCase("produce", "Cherry Tomatoes", "Piccolo", "250 g", listOf("en:vegetables", "en:tomatoes", "en:cherry-tomatoes"), null, "fk-600 Cherry tomatoes"),
        ScannedCase("produce", "Baby Spinach", "Florette", "200 g", listOf("en:vegetables", "en:leaf-vegetables", "en:spinaches"), "Keep refrigerated +1°C to +4°C", "fk-415 Bagged greens / fk-291"),
        ScannedCase("produce", "Mixed Fruit", "Dole", "300 g", listOf("en:plant-based-foods"), null, "Watch out: fk-364 Baby food Fruit?!"),
        ScannedCase("produce", "Mixed Vegetables", "Birds Eye", "500 g", listOf("en:plant-based-foods", "en:frozen-foods", "en:frozen-vegetables"), "Keep frozen at -18°C", "fk-331 Frozen vegetables"),
        ScannedCase("produce", "Garden Peas", "Birds Eye", "800 g", listOf("en:plant-based-foods", "en:frozen-foods", "en:frozen-vegetables", "en:frozen-peas"), "Keep frozen -18°C", "fk-331 Frozen vegetables"),
        ScannedCase("frozen", "Ristorante Pizza Mozzarella", "Dr. Oetker", "335 g", listOf("en:meals", "en:pizzas", "en:frozen-pizzas"), "Bei -18 °C lagern", "fk-571 Frozen pizza"),
        ScannedCase("frozen", "Cookie Dough Ice Cream", "Ben & Jerry's", "465 ml", listOf("en:desserts", "en:frozen-foods", "en:frozen-desserts", "en:ice-creams"), "Keep frozen below -18°C", "fk-317 Ice cream"),
        ScannedCase("frozen", "Classic French Fries", "McCain", "750 g", listOf("en:frozen-foods", "en:frozen-fried-potatoes"), "Keep frozen at -18°C", "fk-313 Frozen potato products"),

        // Meals, Condiments, Grains, Snacks, Beverages
        ScannedCase("meals", "Classic Hummus", "Sabra", "283 g", listOf("en:condiments", "en:sauces", "en:spreads", "en:hummus"), "Keep refrigerated", "fk-181 Commercial hummus"),
        ScannedCase("condiment", "Tomato Ketchup", "Heinz", "570 g", listOf("en:condiments", "en:sauces", "en:tomato-sauces", "en:ketchup"), "After opening refrigerate", "fk-348 Ketchup (fails multi-word name!)"),
        ScannedCase("condiment", "Real Mayonnaise", "Hellmann's", "400 g", listOf("en:condiments", "en:sauces", "en:mayonnaises"), "After opening keep refrigerated", "fk-350 Mayonnaise"),
        ScannedCase("condiment", "Naturally Brewed Soy Sauce", "Kikkoman", "250 ml", listOf("en:condiments", "en:sauces", "en:soy-sauces"), "Refrigerate after opening", "fk-360 Soy sauce or teriyaki sauce"),
        ScannedCase("condiment", "Pesto alla Genovese", "Barilla", "190 g", listOf("en:condiments", "en:sauces", "en:pesto-sauces"), "After opening keep refrigerated", "fk-354 Pesto"),
        ScannedCase("condiment", "Strawberry Jam", "Bonne Maman", "370 g", listOf("en:spreads", "en:sweet-spreads", "en:jams"), "Refrigerate after opening", "fk-347 Jams, jellies, and preserves"),
        ScannedCase("condiment", "Smooth Peanut Butter", "Skippy", "340 g", listOf("en:legumes-and-their-products", "en:spreads", "en:nut-butters", "en:peanut-butters"), "Store in a cool dry place", "fk-387 Peanut butter"),
        ScannedCase("condiment", "Nutella Chocolate Hazelnut Spread", "Ferrero", "400 g", listOf("en:spreads", "en:sweet-spreads", "en:hazelnut-spreads"), "Do not refrigerate", "fk-615 typo 'hazlenut' in table!"),
        ScannedCase("condiment", "Dijon Mustard", "Maille", "215 g", listOf("en:condiments", "en:mustards"), "Refrigerate after opening", "fk-351 Mustard"),
        ScannedCase("condiment", "Sriracha Hot Chili Sauce", "Huy Fong", "435 ml", listOf("en:condiments", "en:sauces", "en:hot-sauces"), null, "fk-559 Hot sauce"),
        ScannedCase("grains", "Spaghetti No. 5", "Barilla", "500 g", listOf("en:pastas", "en:dry-pastas", "en:spaghetti"), "Store in a cool dry place", "fk-335 Pasta (word pasta missing)"),
        ScannedCase("grains", "Basmati White Rice", "Tilda", "1 kg", listOf("en:cereals-and-their-products", "en:rices", "en:basmati-rices"), null, "fk-338 Rice"),
        ScannedCase("grains", "Rolled Oats", "Quaker", "1 kg", listOf("en:cereals-and-their-products", "en:breakfast-cereals", "en:oats"), null, "fk-585 Oats"),
        ScannedCase("canned", "Chopped Tomatoes", "Mutti", "400 g", listOf("en:canned-foods", "en:canned-vegetables", "en:canned-tomatoes"), "Store in a cool dry place", "fk-373 Canned goods"),
        ScannedCase("canned", "Baked Beans in Tomato Sauce", "Heinz", "415 g", listOf("en:canned-foods", "en:canned-legumes", "en:baked-beans"), null, "fk-372 Canned goods"),
        ScannedCase("canned", "Double Concentrated Tomato Paste", "Mutti", "130 g", listOf("en:canned-foods", "en:tomato-pastes"), null, "fk-501 Tomato paste"),
        ScannedCase("canned", "Double Concentrated Tomato Paste", "Mutti", "130 g", listOf("en:condiments", "en:sauces", "en:tomato-sauces", "en:tomato-pastes"), null, "fk-501 Tomato paste (category mismatch when not tagged canned-foods!)"),
        ScannedCase("baking", "Extra Virgin Olive Oil", "Filippo Berio", "500 ml", listOf("en:fats", "en:vegetable-oils", "en:olive-oils"), "Store away from heat and light", "fk-227 Oils (plural vs singular!)"),
        ScannedCase("baking", "Plain White Flour", "McDougalls", "1 kg", listOf("en:flours", "en:wheat-flours"), null, "fk-222 Flour"),
        ScannedCase("baking", "Granulated White Sugar", "Tate & Lyle", "1 kg", listOf("en:sweeteners", "en:sugars"), null, "fk-240 Sugar"),
        ScannedCase("baking", "Pure Clear Honey", "Rowse", "340 g", listOf("en:spreads", "en:sweet-spreads", "en:sweeteners", "en:honeys"), null, "fk-345 Honey"),
        ScannedCase("snacks", "Excellence 70% Dark Chocolate", "Lindt", "100 g", listOf("en:snacks", "en:sweet-snacks", "en:chocolates", "en:dark-chocolates"), "Store in a cool dry place 14°C-18°C", "fk-216 Chocolate"),
        ScannedCase("snacks", "Ready Salted Potato Chips", "Lay's", "150 g", listOf("en:snacks", "en:salty-snacks", "en:chips-and-fries", "en:crisps"), null, "fk-392 Potato chips"),
        ScannedCase("beverage", "Smooth Orange Juice", "Tropicana", "900 ml", listOf("en:beverages", "en:fruit-juices", "en:orange-juices"), "Keep refrigerated 0°C-5°C", "fk-455 Orange juice"),
        ScannedCase("beverage", "Coca-Cola Original Taste", "Coca-Cola", "1.5 L", listOf("en:beverages", "en:sodas", "en:colas"), "Best served chilled at 4°C", "Storage text false positive fridge!"),
        ScannedCase("beverage", "Lager Beer", "Heineken", "6 x 330 ml", listOf("en:beverages", "en:alcoholic-beverages", "en:beers"), "Serve chilled at 3°C", "No beer in table; storage text false positive fridge; multipack qty"),
        ScannedCase("beverage", "Cabernet Sauvignon Red Wine", "Casillero del Diablo", "75 cl", listOf("en:beverages", "en:alcoholic-beverages", "en:wines", "en:red-wines"), "Store at 12°C-16°C", "fk-462 Red wine"),
        ScannedCase("beverage", "Natural Mineral Water", "Evian", "1,5 L", listOf("en:beverages", "en:waters"), null, "fk-413 Water"),

        // Baby food, Pet food, Non-English & Edge cases
        ScannedCase("special", "Organic Apples & Bananas Baby Food", "Ella's Kitchen", "120 g", listOf("en:baby-foods"), "Once opened keep in fridge for 48 hours", "Baby food category/match"),
        ScannedCase("special", "Chicken in Jelly Cat Food", "Whiskas", "85 g", listOf("en:pet-food", "en:cat-food"), null, "Pet food should NOT match human chicken!"),
        ScannedCase("non_english", "Vollmilch 3,5% Fett", "Weihenstephan", "1 L", listOf("en:dairies", "en:milks", "en:whole-milks"), "Gekühlt bei +4°C bis +8°C lagern", "German milk"),
        ScannedCase("non_english", "Lait demi-écrémé UHT", "Lactel", "1 L", listOf("en:dairies", "en:milks", "en:uht-milks"), "Avant ouverture à température ambiante. Après ouverture à +4°C", "French UHT milk"),
        ScannedCase("edge", "Organic Chicken Soup", "Amy's", "14.5 oz", listOf("EN:CANNED-FOODS", "EN:SOUPS"), "Keep below 40°F after opening", "Uppercase tags + Fahrenheit + oz"),
        ScannedCase("edge", "FROZEN MARGHERITA PIZZA", "GOODFELLA'S", "345g", listOf("EN:FROZEN-PIZZAS", "EN:MEALS"), null, "Uppercase tag in StorageHints (case-sensitive!)"),
    )

    @Test
    fun runFullFoodCorpusAudit() {
        val outDir = File(repoRoot, "app/build/reports").apply { mkdirs() }
        val tsvFile = File(outDir, "food-corpus-audit-results.tsv")
        val scannedFile = File(outDir, "food-corpus-scanned-results.tsv")
        val tableAuditFile = File(outDir, "food-table-audit-results.tsv")

        val typed = typedCorpus()
        val typedLines = mutableListOf(
            listOf(
                "index", "group", "input", "top1_id", "top1_name", "top1_subtitle", "top1_alias",
                "top1_category", "top1_usualKind", "top1_days", "top1_openedDays", "top1_afterDate",
                "all_suggestions", "onlyFoodNamed_id", "form_foodId_on_type", "form_area_on_type",
                "form_estimate_days_on_select", "form_area_on_select", "form_nameError", "exception",
            ).joinToString("\t"),
        )

        var typedNoMatch = 0
        var typedOnlyFoodHit = 0
        var typedExceptions = 0

        typed.forEachIndexed { idx, tc ->
            var exc = ""
            var suggestions: List<Suggestion> = emptyList()
            var onlyNamed: Food? = null
            var formTyped = AddFoodForm()
            var formSelected = AddFoodForm()
            var estDaysOnSelect = ""
            var nameErr = ""
            try {
                suggestions = FoodSuggestions.find(tc.input, emptyList(), foods)
                onlyNamed = FoodSuggestions.onlyFoodNamed(tc.input, foods)
                formTyped = AddFoodForm().withName(tc.input, foods, areas)
                nameErr = formTyped.nameError()?.name.orEmpty()
                val first = suggestions.firstOrNull()
                if (first != null) {
                    formSelected = formTyped.withSuggestion(first, foods, areas)
                    val est = formSelected.estimate(emptyList(), areas, foods, today)
                    estDaysOnSelect = est?.let { today.daysUntil(it.date).toString() } ?: "none"
                }
                // Also test action() and storageAdvice() for crashes
                formTyped.storageAdvice(emptyList(), foods)
                formTyped.action(emptyList(), areas, foods, today)
                formSelected.storageAdvice(emptyList(), foods)
                formSelected.action(emptyList(), areas, foods, today)
            } catch (t: Throwable) {
                typedExceptions++
                exc = "${t::class.simpleName}: ${t.message}"
            }

            if (suggestions.isEmpty()) typedNoMatch++
            if (onlyNamed != null) typedOnlyFoodHit++

            val top1 = suggestions.firstOrNull() as? Suggestion.OfFood
            val f = top1?.food
            val allSug = suggestions.joinToString(" | ") { s ->
                val of = s as Suggestion.OfFood
                val sub = of.food.subtitle?.let { " ($it)" } ?: ""
                val al = of.alias?.let { " [alias:$it]" } ?: ""
                "${of.food.id}:${of.food.name}$sub$al"
            }

            typedLines += listOf(
                (idx + 1).toString(),
                tc.group,
                tc.input.replace("\t", "\\t").replace("\n", "\\n"),
                f?.id.orEmpty(),
                f?.name.orEmpty(),
                f?.subtitle.orEmpty(),
                top1?.alias.orEmpty(),
                f?.category?.key.orEmpty(),
                f?.usualKind?.key.orEmpty(),
                f?.days?.entries?.joinToString(",") { "${it.key.key}=${it.value}" }.orEmpty(),
                f?.openedDays?.entries?.joinToString(",") { "${it.key.key}=${it.value}" }.orEmpty(),
                f?.afterDate?.key.orEmpty(),
                allSug,
                onlyNamed?.id.orEmpty(),
                formTyped.foodId.orEmpty(),
                formTyped.storageAreaId,
                estDaysOnSelect,
                if (top1 != null) formSelected.storageAreaId else "",
                nameErr,
                exc,
            ).joinToString("\t")
        }
        tsvFile.writeText(typedLines.joinToString("\n") + "\n")

        // Part 2: Scanned products
        val scanned = scannedCorpus()
        val scannedLines = mutableListOf(
            listOf(
                "index", "group", "product_name", "brands", "quantity_in", "categories", "storage_text",
                "out_name", "out_category", "out_foodId", "out_foodName", "out_foodSubtitle",
                "out_qty", "out_unit", "out_hintKind", "form_area", "form_est_days", "expectedNote", "exception",
            ).joinToString("\t"),
        )
        var scannedMatched = 0
        var scannedExceptions = 0
        scanned.forEachIndexed { idx, sc ->
            var exc = ""
            try {
                val lp = LookedUpProduct(sc.name, sc.brands, sc.quantity, sc.categories, sc.storageText)
                val res = ScannedFoods.found("0000000000000", lp, foods, hints)
                val form = AddFoodForm.scanned(res, StorageArea.fridge.id, '.').withUsualArea(foods, areas)
                val food = res.foodId?.let(foods::food)
                val est = form.estimate(emptyList(), areas, foods, today)
                val estDays = est?.let { today.daysUntil(it.date).toString() } ?: "none"
                if (food != null) scannedMatched++
                scannedLines += listOf(
                    (idx + 1).toString(),
                    sc.group,
                    sc.name,
                    sc.brands.orEmpty(),
                    sc.quantity.orEmpty(),
                    sc.categories.joinToString(","),
                    sc.storageText.orEmpty(),
                    res.name,
                    res.category.orEmpty(),
                    res.foodId.orEmpty(),
                    food?.name.orEmpty(),
                    food?.subtitle.orEmpty(),
                    res.quantity?.toString().orEmpty(),
                    res.unit.orEmpty(),
                    res.storageKind.orEmpty(),
                    form.storageAreaId,
                    estDays,
                    sc.expectedNote,
                    exc,
                ).joinToString("\t")
            } catch (t: Throwable) {
                scannedExceptions++
                exc = "${t::class.simpleName}: ${t.message}"
                scannedLines += listOf((idx + 1).toString(), sc.group, sc.name, "", "", "", "", "", "", "", "", "", "", "", "", "", "", sc.expectedNote, exc).joinToString("\t")
            }
        }
        scannedFile.writeText(scannedLines.joinToString("\n") + "\n")

        // Part 3: Automated audit of all 661 foods in spec/foods.json
        val auditLines = mutableListOf(
            listOf("check", "food_id", "name", "subtitle", "category", "usualKind", "days", "openedDays", "afterDate", "detail").joinToString("\t"),
        )
        fun flag(check: String, food: Food, detail: String) {
            auditLines += listOf(
                check,
                food.id,
                food.name,
                food.subtitle.orEmpty(),
                food.category.key,
                food.usualKind?.key.orEmpty(),
                food.days.entries.joinToString(",") { "${it.key.key}=${it.value}" },
                food.openedDays.entries.joinToString(",") { "${it.key.key}=${it.value}" },
                food.afterDate.key,
                detail,
            ).joinToString("\t")
        }

        foods.foods.forEach { f ->
            val p = f.days[StorageKind.PANTRY]
            val fr = f.days[StorageKind.FRIDGE]
            val fz = f.days[StorageKind.FREEZER]
            val opP = f.openedDays[StorageKind.PANTRY]
            val opFr = f.openedDays[StorageKind.FRIDGE]

            if (f.afterDate == AfterDateClass.STRICT && fr != null && fr > 21) {
                flag("STRICT_LONG_FRIDGE", f, "strict food with fridge=$fr days")
            }
            if (f.afterDate == AfterDateClass.STRICT && p != null && p > 7) {
                flag("STRICT_LONG_PANTRY", f, "strict food with pantry=$p days")
            }
            if (f.afterDate == AfterDateClass.STRICT && f.usualKind == StorageKind.PANTRY) {
                flag("STRICT_USUAL_PANTRY", f, "strict food defaults to pantry")
            }
            if (f.afterDate == AfterDateClass.STRICT && opFr != null && opFr > 14) {
                flag("STRICT_LONG_OPENED_FRIDGE", f, "strict food with openedDays.fridge=$opFr")
            }
            if (opP != null && p != null && opP > p) {
                flag("OPENED_LONGER_THAN_UNOPENED", f, "openedDays.pantry=$opP > days.pantry=$p")
            }
            if (opFr != null && fr != null && opFr > fr) {
                flag("OPENED_LONGER_THAN_UNOPENED", f, "openedDays.fridge=$opFr > days.fridge=$fr")
            }
            if (opFr != null && opFr > 180) {
                flag("VERY_LONG_OPENED_FRIDGE", f, "openedDays.fridge=$opFr")
            }
            if (fr != null && fz != null && fr > fz) {
                flag("FRIDGE_LONGER_THAN_FREEZER", f, "fridge=$fr > freezer=$fz")
            }
            if (p != null && fr != null && p > fr) {
                flag("PANTRY_LONGER_THAN_FRIDGE", f, "pantry=$p > fridge=$fr")
            }
            if (f.usualKind != null && f.days[f.usualKind] == null) {
                flag("USUAL_KIND_HAS_NO_DAYS", f, "usualKind=${f.usualKind?.key} has no days -> no estimate on add")
            }
            if (f.usualKind == null) {
                flag("NO_USUAL_KIND", f, "usualKind is null")
            }
            if (f.days.isEmpty()) {
                flag("NO_DAYS_AT_ALL", f, "days is empty")
            }
            if (f.keywords.isEmpty()) {
                flag("EMPTY_KEYWORDS", f, "keywords is empty")
            }
            // Tip contradicts days
            f.tips.forEach { (kind, tip) ->
                val low = tip.lowercase()
                if (("not recommended" in low || "do not refrigerate" in low || "do not freeze" in low) && f.days[kind] != null) {
                    flag("TIP_CONTRADICTS_DAYS", f, "tip for ${kind.key} says '$tip' yet days.${kind.key}=${f.days[kind]}")
                }
                if ("highly perishable" in low && f.usualKind == kind) {
                    flag("TIP_CONTRADICTS_USUAL_KIND", f, "tip for ${kind.key} says '$tip' yet usualKind=${kind.key}")
                }
            }
            // Check KeepTime.ofDays on all days/openedDays
            (f.days.values + f.openedDays.values).forEach { d ->
                KeepTime.ofDays(d)
                if (d <= 0) flag("NON_POSITIVE_DAYS", f, "days=$d")
            }
        }

        // Duplicate name groups (causes onlyFoodNamed to return null)
        val byLowerName = foods.foods.groupBy { Names.clean(it.name).lowercase() }
        byLowerName.filter { it.value.size > 1 }.forEach { (lname, group) ->
            val commonCount = group.count { it.common }
            if (commonCount > 0 || group.size >= 3) {
                auditLines += listOf(
                    "DUPLICATE_NAME_GROUP",
                    group.joinToString(",") { it.id },
                    group.first().name,
                    "count=${group.size}, common=$commonCount",
                    group.map { it.category.key }.distinct().joinToString(","),
                    "", "", "", "",
                    "onlyFoodNamed('${group.first().name}')=${FoodSuggestions.onlyFoodNamed(group.first().name, foods)?.id}",
                ).joinToString("\t")
            }
        }

        // Sticky FoodSuggestions.fits anomalies
        val stickyChecks = listOf(
            "fk-335" to "Eggs",         // Pasta (dry, without eggs) -> "Eggs"
            "fk-284" to "Egg",          // Eggplant -> "Egg"
            "fk-202" to "Nuts",         // Doughnuts -> "Nuts" (keyword "nut")
            "fk-146" to "Cat food",     // Fatty fish -> "Cat food" (keyword "cat")
            "fk-256" to "Grapes",       // Citrus fruit -> "Grapes" (keyword "grape")
            "fk-479" to "Pickle",       // Prickly pear -> "Pickle" (keyword "pickle")
            "fk-461" to "Flour",        // Whole wheat bread -> "Flour" (keyword "flour")
            "fk-174" to "Raw beef meat",// Leftovers without meat -> "Raw beef meat" (keyword "meat")
            "fk-373" to "Food",         // Canned goods -> "Food" (keyword "food")
            "fk-149" to "Dog food",     // Surimi seafood -> "Dog food" (keyword "food")
        )
        stickyChecks.forEach { (id, newName) ->
            val f = foods.food(id)
            if (f != null) {
                val fits = FoodSuggestions.fits(f, newName)
                val formAfter = AddFoodForm(name = f.name, foodId = f.id, category = f.category)
                    .withName(newName, foods, areas)
                if (fits) {
                    flag("STICKY_FITS_BUG", f, "withName('$newName') KEEPS foodId=${formAfter.foodId} (${f.name}: ${f.subtitle})!")
                }
            }
        }

        // Check BeforeDateTips references
        beforeTips.tips.forEach { tip ->
            tip.foods.forEach { fid ->
                val f = foods.food(fid)
                if (f == null) {
                    auditLines += listOf("BROKEN_TIP_REF", fid, tip.id, "", "", "", "", "", "", "missing food").joinToString("\t")
                } else if (tip.kind.key == "freeze" && StorageKind.FREEZER !in f.days) {
                    flag("FREEZE_TIP_NO_FREEZER_DAYS", f, "tip ${tip.id} has kind=freeze but no freezer days")
                }
            }
        }

        // Part 4: Exception / fuzzing torture test
        val fuzzInputs = listOf(
            "", " ", "\t\r\n", "\u0000", "\u200B", "\uFEFF",
            "a", "ab", "a".repeat(10_000),
            "🥛🍎🧀🥩🐟🥦🍞🍝🥫🍫🍺🍷☕",
            "🌶️", "👨‍👩‍👧‍👦", "\uD83D", // lone surrogate
            ".*+?^${'$'}()|[]\\", "\\s+", "%s%n%d", "'; DROP TABLE foods;--",
            "الإسلام", "العربية", "日本語の食べ物", "한국어 김치", "עברית", "ไทย",
            "I", "İ", "ı", "ß", "ﬁ", "ﬀ", // Turkish dotted I & ligatures
        )
        var fuzzExceptions = 0
        fuzzInputs.forEach { s ->
            try {
                FoodSuggestions.find(s, emptyList(), foods)
                FoodSuggestions.onlyFoodNamed(s, foods)
                foods.foods.first().let { FoodSuggestions.fits(it, s) }
                AddFoodForm().withName(s, foods, areas).action(emptyList(), areas, foods, today)
                ProductNames.of(LookedUpProduct(s, s, s, listOf(s), s))
                ProductCategories.of(listOf(s))
                FoodMatch.find(s, null, foods)
                PackQuantity.parse(s)
                hints.of(s, listOf(s))
                StorageTexts.clean(s)
                Names.clean(s)
            } catch (t: Throwable) {
                fuzzExceptions++
                auditLines += listOf("FUZZ_EXCEPTION", "", s.take(30), "", "", "", "", "", "", "${t::class.simpleName}: ${t.message}").joinToString("\t")
            }
        }

        // Extreme PackQuantity & StorageHints fuzzing
        listOf(
            "99999.99 kg", "99999.999 kg", "100000 g", "0.00 g", "-5 g", "0.01 ml",
            "99999 cl", "99999 dl", "99999.99 dl", "1e5 g",
        ).forEach { q ->
            try {
                val parsed = PackQuantity.parse(q)
                auditLines += listOf("PACK_QTY_EDGE", "", q, "", "", "", "", "", "", "parsed=$parsed").joinToString("\t")
            } catch (t: Throwable) {
                fuzzExceptions++
                auditLines += listOf("PACK_QTY_EXCEPTION", "", q, "", "", "", "", "", "", "${t::class.simpleName}: ${t.message}").joinToString("\t")
            }
        }

        listOf(
            "Keep at -18°C", "Keep at +4°C", "Keep at 0-4°C", "Keep below 40°F",
            "Keep at -999°C", "Keep at 999°C", "Keep at 9999°C", "Keep at °C",
            "Store at 15°C - 25°C. Once opened keep at 4°C",
            "Store at room temp. Serve chilled at 6°C",
            "After opening keep at 4°C",
            "Best served at 4°C",
        ).forEach { st ->
            try {
                val hint = hints.of(st, emptyList())
                auditLines += listOf("STORAGE_HINT_EDGE", "", st, "", "", "", "", "", "", "hint=$hint").joinToString("\t")
            } catch (t: Throwable) {
                fuzzExceptions++
                auditLines += listOf("STORAGE_HINT_EXCEPTION", "", st, "", "", "", "", "", "", "${t::class.simpleName}: ${t.message}").joinToString("\t")
            }
        }

        tableAuditFile.writeText(auditLines.joinToString("\n") + "\n")

        println("=== FOOD CORPUS AUDIT SUMMARY ===")
        println("Typed corpus entries: ${typed.size} (no-match: $typedNoMatch, onlyFoodNamed hits: $typedOnlyFoodHit, exceptions: $typedExceptions)")
        println("Scanned corpus entries: ${scanned.size} (food matched: $scannedMatched, exceptions: $scannedExceptions)")
        println("Food table entries audited: ${foods.foods.size}, flags written: ${auditLines.size - 1}")
        println("Fuzz exceptions: $fuzzExceptions")
        println("Typed results TSV: ${tsvFile.absolutePath}")
        println("Scanned results TSV: ${scannedFile.absolutePath}")
        println("Table audit TSV: ${tableAuditFile.absolutePath}")
    }
}
