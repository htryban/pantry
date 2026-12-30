package com.trydent.pantry.core.food

import com.trydent.pantry.model.PantryItem
import com.trydent.pantry.model.PantryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wording, synonym and spelling tolerance. Each pair is pantry item to recipe line. */
class PantryMatchWordingTest {
    private fun item(name: String, status: PantryStatus = PantryStatus.IN_STOCK) = PantryItem(id = name, name = name, status = status)

    private fun check(expected: MatchStatus, vararg pairs: Pair<String, String>) {
        val wrong = pairs.filter { (have, line) -> PantryMatch.match(line, listOf(item(have))).status != expected }
        assertEquals("expected $expected", emptyList<Pair<String, String>>(), wrong)
    }

    private fun have(vararg pairs: Pair<String, String>) = check(MatchStatus.HAVE, *pairs)
    private fun missing(vararg pairs: Pair<String, String>) = check(MatchStatus.MISSING, *pairs)

    /** Having the food counts, whatever the recipe does with it. */
    @Test fun plainRice() {
        have(
            "Rice" to "1 1/2 cups white rice", "Rice" to "3 cups long grain rice", "Rice" to "2 cups cooked jasmine rice", "White rice" to "1 cup rice",
            "Basmati rice" to "1 cup long-grain white rice", "Brown rice" to "1 cup long grain brown rice",
        )
        missing(
            "Rice" to "2 tbsp rice vinegar", "Rice" to "1 cup cauliflower rice", "White rice" to "1 cup brown rice", "Rice" to "1 cup arborio rice",
            "Rice" to "8 oz rice noodles", "Rice vinegar" to "1 cup white rice",
        )
    }

    @Test fun anyWayOfCuttingIt() {
        val lines = listOf(
            "1 avocado, sliced", "sliced avocado", "1 sliced avocado, for serving", "avocado slices", "1 ripe avocado, pitted and thinly sliced",
            "½ avocado, mashed", "1 cup mashed avocado", "2 cups diced avocado", "1 avocado (peeled, pitted, and cubed)", "1 large Hass avocado",
            "1/2 of an avocado", "avocado halves", "1 small avocado - chopped", "avocado chunks", "2 medium-ripe avocados", "avocado, for topping",
            "1 avocado, halved, pitted, and sliced lengthwise", "thinly sliced avocado (optional)", "fresh avocado slices, to serve",
        )
        for (have in listOf("Avocado", "Avocados", "Hass avocado", "Avacado", "Ripe avocados")) {
            assertEquals("having $have", emptyList<String>(), lines.filter { PantryMatch.match(it, listOf(item(have))).status != MatchStatus.HAVE })
        }
        have(
            "Tomatoes" to "2 roma tomatoes, seeded and diced", "Tomato" to "tomato slices", "Cucumber" to "1 English cucumber, sliced",
            "Carrots" to "1 cup matchstick carrots", "Onion" to "1/2 onion, thinly sliced", "Mushrooms" to "8 oz sliced mushrooms",
            "Bananas" to "3 very ripe mashed bananas", "Apple" to "1 apple, cored and sliced", "Lemon" to "lemon slices, for serving",
            "Eggs" to "4 hard-boiled eggs, sliced", "Spinach" to "2 cups packed baby spinach", "Butter" to "4 tbsp butter, melted and cooled",
            "Lime" to "a squeeze of lime juice", "Half and half" to "1/2 cup half and half", "Eggs" to "2 hard boiled eggs",
            "Potatoes" to "2 lbs potatoes, peeled and cut into 1-inch cubes", "Cabbage" to "3 cups thinly shredded cabbage",
        )
        missing(
            "Milk" to "1 cup half and half", "Half and half" to "1 cup milk", "Tomatoes" to "1 cup sun dried tomatoes in oil", "Eggplant" to "2 eggs",
            "Avocado" to "2 tbsp avocado oil", "Avocado oil" to "1 avocado, sliced", "Tomato paste" to "1 tomato, sliced", "Tomatoes" to "2 tbsp tomato paste",
            "Potato chips" to "2 potatoes, sliced", "Banana peppers" to "1 banana, sliced", "Apple cider vinegar" to "1 apple, sliced",
        )
    }

    @Test fun cutsAndForms() {
        have(
            "Avocados" to "2 cups cubed avocado", "Broccoli" to "3 cups broccoli florets", "Garlic" to "6 garlic cloves",
            "Garlic" to "2 cloves crushed garlic", "Cilantro" to "a handful of cilantro leaves", "Basil" to "10 torn basil leaves",
            "Spinach" to "4 cups spinach leaves", "Lime" to "lime wedges to serve", "Ginger" to "2 inch piece ginger",
            "Celery" to "3 celery ribs", "Celery" to "1 celery stick", "Butter" to "cold butter cubes", "Feta" to "crumbled feta",
            "Carrots" to "julienned carrot", "Bay leaves" to "1 bay leaf", "Curry leaves" to "8 curry leaves",
            "Potato wedges" to "potato wedges",
        )
        missing(
            "Lime" to "4 lime leaves", "Bay leaf" to "bay", "Tomato" to "crushed tomatoes", "Chicken stock" to "1 chicken stock cube",
            "Cloves" to "2 cloves garlic", "Garlic" to "ground cloves", "Onion" to "onion rings mix",
        )
    }

    @Test fun accentsCheesesAndSynonyms() {
        have(
            "Jalapeno" to "2 jalapeños", "Crème fraîche" to "creme fraiche", "Parmesan" to "parmesan cheese",
            "Mozzarella cheese" to "fresh mozzarella", "Cheddar" to "mild cheddar cheese", "Cheddar cheese" to "a block of sharp cheddar",
            "Feta cheese" to "feta", "Beef stock" to "beef broth", "Mayonnaise" to "mayo", "Barbecue sauce" to "bbq sauce",
            "Ketchup" to "catsup", "Chile flakes" to "a pinch of red pepper flakes", "Red pepper flakes" to "chilli flakes",
            "Yogurt" to "natural yoghurt", "Parmigiano Reggiano" to "shaved parmesan",
        )
        missing("Shredded cheese" to "cheddar cheese", "Cheese" to "cream cheese", "Cheese" to "cottage cheese", "Chicken stock" to "beef broth")
    }

    @Test fun varieties() {
        have(
            "Onion" to "1 white onion", "Red onion" to "1 yellow onion", "Bell peppers" to "1 orange bell pepper",
            "Green bell pepper" to "red bell pepper", "Potatoes" to "russet potatoes", "Red potatoes" to "2 potatoes",
            "Yogurt" to "greek yogurt",
        )
        missing(
            "Green onion" to "1 onion", "Onion" to "a bunch of scallions", "Potatoes" to "sweet potato", "Sweet potato" to "potato",
            "Mustard" to "honey mustard", "Honey mustard" to "mustard",
        )
    }

    @Test fun alternativesOnTheLine() {
        have(
            "Margarine" to "1 tbsp butter or margarine", "Brown rice" to "white or brown rice", "White rice" to "white or brown rice",
            "Smoked paprika" to "paprika or smoked paprika", "Vegetable stock" to "chicken or vegetable broth",
            "Canola oil" to "olive or canola oil", "Lime juice" to "lemon or lime juice",
            "Yellow bell pepper" to "1 red, yellow or green bell pepper", "Chicken breast" to "chicken thighs or breasts",
        )
        missing("Chicken" to "chicken or vegetable broth", "Turkey breast" to "chicken thighs or breasts", "Oil" to "butter or margarine")
        assertEquals("white rice", PantryMatch.key("2 cups uncooked white or brown rice"))
        assertEquals("chicken broth", PantryMatch.key("chicken or vegetable broth"))
        assertEquals("butter", PantryMatch.key("butter or olive oil"))
    }

    @Test fun alternativesPreferWhatIsOnHand() {
        val pantry = listOf(item("Butter", PantryStatus.OUT), item("Margarine"))
        assertEquals("Margarine", PantryMatch.match("butter or margarine", pantry).item?.name)
        assertEquals(MatchStatus.STAPLE, PantryMatch.match("chicken broth or water", listOf(item("Chicken broth", PantryStatus.OUT))).status)
    }

    @Test fun oneWayDerivations() {
        have(
            "Eggs" to "3 egg yolks", "Eggs" to "1 large egg white", "Egg whites" to "2 egg whites",
            "Lemons" to "juice of 2 lemons", "Lemon" to "zest of one lemon", "Lime" to "1 tbsp lime juice",
            "Lemon" to "zest and juice of 1 lemon", "Lemon juice" to "juice of 1 lemon", "Chicken thighs" to "1 lb chicken",
            "Chicken breast" to "shredded cooked chicken", "Penne" to "8 oz pasta", "Fusilli" to "short pasta",
            "Pasta" to "linguine", "Pasta" to "penne pasta", "Fettuccine" to "fettucine pasta",
        )
        missing(
            "Egg whites" to "2 eggs", "Lemon juice" to "1 lemon", "Lemon juice" to "zest of 1 lemon", "Lime" to "lemon juice",
            "Chicken broth" to "1 lb chicken", "Penne" to "spaghetti", "Pasta" to "pasta sauce", "Pasta" to "taco shells",
        )
    }

    @Test fun typos() {
        have(
            "Avacados" to "1 avocado", "Avocado" to "avacado", "Tomatos" to "tomatoes", "Brocolli" to "broccoli",
            "Mozarella" to "mozzarella", "Parmesean cheese" to "parmesan", "Zuchini" to "zucchini",
            "Worchestershire sauce" to "worcestershire sauce", "Cinamon" to "cinnamon", "Mayonaise" to "mayo",
            "Gochujang" to "gochujnag", "Shirodashi" to "shirodashl",
        )
        missing(
            "Beef" to "beet", "Pears" to "peas", "Beans" to "beets", "Lime" to "thyme", "Thyme" to "lime", "Coffee" to "toffee",
            "Leek" to "leaf", "Plum" to "plumcot", "Cumin" to "curry", "Chives" to "olives", "Mint" to "mince", "Oats" to "goat",
            "Celery" to "celeriac", "Cassava" to "cassata",
        )
    }

    @Test fun uncommonFoodsAreNotCorrected() {
        val foods = """
            gochujang farro freekeh mirin tahini orzo sumac halloumi ponzu cassava jicama celeriac chicory harissa zaatar furikake
            sambal tempeh seitan paneer labneh kefir quark dashi kombu wakame udon soba ramen congee amaranth millet spelt kamut
            sorghum fonio bulgur verjus jaggery panela muscovado nigella ajwain mahlab mastic togarashi doubanjiang gochugaru
            shallot sorrel purslane mizuna tatsoi gailan callaloo ackee okra opo lychee rambutan durian cherimoya feijoa sapote
            quince loquat damson abalone bottarga surimi branzino guanciale coppa nduja linguica boudin queso cotija burrata
            taleggio fontina raclette mocha chai sencha rooibos scone roti paratha puri naan lavash injera dosa idli pupusa sope
            toum aioli romesco chermoula muhammara shirodashi andouille cassata bream savoy tamari tamarind matzo masa miso
        """.trim().split(Regex("\\s+"))
        assertEquals(emptyList<String>(), foods.filter { Typo.correct(it) != it })
    }

    @Test fun noVocabularyWordIsEverChanged() {
        assertTrue(FoodWords.VOCABULARY.size > 500)
        val changed = FoodWords.VOCABULARY.filter { it !in FoodWords.SPELLINGS && Typo.correct(it) != it }
        assertEquals(emptyList<String>(), changed)
        // other spellings resolve to a word that stays put
        assertEquals(emptyList<String>(), FoodWords.SPELLINGS.values.filter { Typo.correct(it) != it })
    }

    @Test fun keyStaysStrictForMerging() {
        for ((a, b) in listOf(
            "red onion" to "onion", "Greek yogurt" to "yogurt", "parmesan" to "parmesan cheese", "beef stock" to "beef broth",
            "lemon juice" to "lemon", "chicken thighs" to "chicken", "penne" to "pasta", "potato wedges" to "potatoes",
            "Avacados" to "avocados",
        )) assertTrue("$a / $b", PantryMatch.key(a) != PantryMatch.key(b))
        assertEquals(PantryMatch.key("Jalapeños"), PantryMatch.key("jalapeno"))
    }
}
