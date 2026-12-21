package com.trydent.pantry.core.receipt

import com.trydent.pantry.model.PantryLocation

/** Static word lists for [ReceiptParser]. */
internal object ReceiptLexicon {
    /** Receipt abbreviation -> expansion (empty string = drop the token). Keys are lower case. */
    val abbreviations: Map<String, String> = mapOf(
        "fro" to "frozen", "frz" to "frozen", "frzn" to "frozen", "anml" to "animal", "shri" to "shrimp", "lq" to "liquid", "wmns" to "womens",
        "sunc" to "sunchips", "smfd" to "smartfood", "pc" to "", "har" to "harvest",
        "crshd" to "crushed", "crsh" to "crushed", "cr" to "", "tom" to "tomatoes", "toms" to "tomatoes", "tmto" to "tomato",
        "tmtos" to "tomatoes", "diced" to "diced", "dcd" to "diced", "whl" to "whole", "wh" to "whole",
        "org" to "", "orgnc" to "", "organic" to "", "natl" to "", "nat" to "",
        "chkn" to "chicken", "chk" to "chicken", "ckn" to "chicken", "brst" to "breast", "brsts" to "breast", "bnls" to "boneless",
        "bnlss" to "boneless", "sknls" to "skinless", "skls" to "skinless", "thgh" to "thigh", "thghs" to "thighs", "drmstk" to "drumsticks",
        "grnd" to "ground", "grd" to "ground", "gr" to "ground", "bf" to "beef", "brk" to "pork", "prk" to "pork", "pk" to "pork", "trky" to "turkey", "trk" to "turkey",
        "pep" to "pepper", "ppr" to "pepper", "pepr" to "pepper", "blk" to "black", "grn" to "green", "rd" to "red", "yel" to "yellow", "ylw" to "yellow",
        "oni" to "onion", "onn" to "onion", "onns" to "onions", "onin" to "onion", "gar" to "garlic", "garl" to "garlic", "grlc" to "garlic",
        "pot" to "potato", "pota" to "potato", "potat" to "potato", "potatos" to "potatoes", "swt" to "sweet", "sw" to "sweet",
        "brd" to "bread", "brea" to "bread", "mlk" to "milk", "chs" to "cheese", "chz" to "cheese", "chse" to "cheese", "chd" to "cheddar", "chdr" to "cheddar",
        "shrd" to "shredded", "shr" to "shredded", "slcd" to "sliced", "slc" to "sliced", "mozz" to "mozzarella", "moz" to "mozzarella", "mozzar" to "mozzarella",
        "parm" to "parmesan", "parmes" to "parmesan", "ricot" to "ricotta", "crm" to "cream", "cream" to "cream", "sr" to "sour", "swt" to "sweet",
        "ygrt" to "yogurt", "yog" to "yogurt", "yogrt" to "yogurt", "gk" to "greek", "grk" to "greek",
        "btr" to "butter", "bttr" to "butter", "butr" to "butter", "marg" to "margarine",
        "egg" to "eggs", "eggs" to "eggs", "lg" to "", "lrg" to "", "med" to "", "sm" to "", "xl" to "", "jmb" to "", "jumbo" to "",
        "spn" to "spinach", "spnch" to "spinach", "spin" to "spinach", "lett" to "lettuce", "ltc" to "lettuce", "rom" to "romaine", "brocc" to "broccoli", "brccli" to "broccoli",
        "cauli" to "cauliflower", "crt" to "carrots", "crts" to "carrots", "carr" to "carrots", "cel" to "celery", "cuc" to "cucumber", "cucmb" to "cucumber", "zuc" to "zucchini", "zucch" to "zucchini",
        "mush" to "mushrooms", "mshrm" to "mushrooms", "mshrms" to "mushrooms", "avo" to "avocado", "avcd" to "avocado", "avocdo" to "avocado",
        "bns" to "beans", "bn" to "bean", "blkbns" to "black beans", "kdny" to "kidney", "gb" to "green beans", "grnbn" to "green beans", "chkpea" to "chickpeas", "garb" to "garbanzo",
        "rce" to "rice", "rc" to "rice", "jsmn" to "jasmine", "bsmti" to "basmati", "pst" to "pasta", "pasta" to "pasta", "spag" to "spaghetti", "spgh" to "spaghetti", "mac" to "macaroni", "pne" to "penne", "nood" to "noodles", "ndl" to "noodle",
        "sce" to "sauce", "sc" to "sauce", "sau" to "sauce", "mrnra" to "marinara", "mar" to "marinara", "pzza" to "pizza", "slsa" to "salsa",
        "oil" to "oil", "evoo" to "olive oil", "olv" to "olive", "ol" to "olive", "veg" to "vegetable", "vegtbl" to "vegetable", "cnla" to "canola", "ev" to "extra virgin", "xvrgn" to "extra virgin",
        "flr" to "flour", "sgr" to "sugar", "sug" to "sugar", "brn" to "brown", "pwdr" to "powder", "pdr" to "powder", "pwd" to "powder", "bkg" to "baking", "vnla" to "vanilla", "extr" to "extract", "cnmn" to "cinnamon",
        "stk" to "steak", "rst" to "roast", "bcn" to "bacon", "bac" to "bacon", "sausg" to "sausage", "saus" to "sausage", "sssg" to "sausage", "hm" to "ham", "slmn" to "salmon", "salm" to "salmon", "shrmp" to "shrimp", "shrp" to "shrimp", "tna" to "tuna", "frzn" to "frozen", "frz" to "frozen", "frzn" to "frozen", "fz" to "frozen",
        "bnn" to "bananas", "bnna" to "bananas", "bana" to "bananas", "banana" to "bananas", "appl" to "apples", "app" to "apples", "orng" to "orange", "oj" to "orange juice", "lmn" to "lemon", "lm" to "lime", "strwbry" to "strawberries", "strwb" to "strawberries", "blubry" to "blueberries", "grps" to "grapes", "grp" to "grapes",
        "cnd" to "canned", "cn" to "canned", "stk" to "steak", "cknbrth" to "chicken broth", "brth" to "broth", "stck" to "stock", "bth" to "broth", "ltl" to "", "pk" to "", "pkg" to "", "pkt" to "",
        "tort" to "tortillas", "trtla" to "tortillas", "trtlla" to "tortillas", "chip" to "chips", "chps" to "chips", "crkr" to "crackers", "crckr" to "crackers", "cer" to "cereal", "cerl" to "cereal", "oat" to "oats", "oatml" to "oatmeal", "pnut" to "peanut", "pb" to "peanut butter", "jly" to "jelly", "hny" to "honey", "syr" to "syrup", "mayo" to "mayonnaise", "mstrd" to "mustard", "ktchp" to "ketchup", "vngr" to "vinegar", "vin" to "vinegar", "soy" to "soy", "sce" to "sauce",
        "wtr" to "water", "jc" to "juice", "juic" to "juice", "cof" to "coffee", "cff" to "coffee", "coff" to "coffee", "tea" to "tea", "wnt" to "wheat", "wht" to "wheat", "wg" to "whole grain", "ww" to "whole wheat", "ff" to "fat free", "lf" to "low fat", "rf" to "reduced fat", "2pct" to "2%", "1pct" to "1%",
        "hvy" to "heavy", "whp" to "whipping", "whpd" to "whipped", "hf" to "half", "cmpd" to "", "whpg" to "whipping", "gal" to "", "lb" to "", "oz" to "", "ct" to "", "doz" to "", "dz" to "", "frsh" to "fresh", "fr" to "fresh", "frs" to "fresh", "grated" to "grated", "grt" to "grated", "ital" to "italian", "mex" to "mexican",
    )

    /** Leading store-brand tokens that carry no information. */
    val brandPrefixes: Set<String> = setOf(
        "gv", "kirkland", "ks", "365", "sig", "signature", "sel", "simply", "ht", "kro", "krgr", "kroger", "gg", "mm", "ss", "wf", "tj", "pc", "gw",
        "ps", "mp", "mkt", "mrkt", "great", "value", "member", "equate", "bkr", "bakers", "wm", "wmt", "up", "up&up", "good&gather",
    )

    /** Words that mean the line is not food (matched against tokens of the line). */
    val nonFoodWords: Set<String> = setOf(
        "bag", "bags", "deposit", "dep", "crv", "bottle", "bttl", "can deposit", "paper", "towel", "towels", "tissue", "tissues", "detergent", "soap", "batteries", "battery",
        "bleach", "cleaner", "sponge", "sponges", "foil", "saran", "ziploc", "trash", "garbage", "lightbulb", "bulb", "shampoo", "conditioner", "toothpaste", "toothbrush",
        "deodorant", "razor", "razors", "diaper", "diapers", "wipes", "vitamin", "vitamins", "candle", "litter", "napkin", "napkins", "plates", "utensils", "cutlery",
        "lotion", "floss", "mouthwash", "tampons", "pads", "gift", "giftcard", "lottery", "lotto", "fee", "tobacco", "cigarettes", "lighter", "magazine", "newspaper", "stamp", "stamps",
        "charcoal", "propane", "flowers", "bouquet", "balloon", "card", "dog", "cat", "pet", "puppy", "kitten", "dishwasher", "dish", "laundry", "febreze", "lysol", "clorox", "tide", "bounty", "charmin",
        "scott", "kleenex", "cotton", "bandage", "bandaids", "tylenol", "ibuprofen", "advil", "medicine", "sunscreen", "pens", "pen", "tape", "glue", "light", "fertilizer", "mulch", "seed", "tp", "deo",
    )

    /** Phrases that make a line header/footer/payment junk. Matched as whole words against the upper-cased line. */
    val junkPatterns: List<Regex> = listOf(
        "SUB\\s*TOTAL", "TOTAL", "\\bTAX\\b", "\\bTAX\\s*\\d", "SALES TAX", "\\bCHANGE\\b", "BALANCE", "\\bCASH\\b", "\\bVISA\\b", "MASTERCARD", "\\bMC\\b", "\\bAMEX\\b", "DISCOVER", "\\bDEBIT\\b", "\\bCREDIT\\b",
        "\\bAUTH\\b", "AUTH\\s*(CODE|#)", "APPROV", "\\bAPPR\\b", "\\bSAVINGS?\\b", "YOU SAVED", "\\bCOUPON", "\\bDISCOUNT", "ITEMS? SOLD", "ITEM COUNT", "\\bEBT\\b", "\\bSNAP\\b", "TENDER",
        "THANK", "WELCOME", "\\bSURVEY\\b", "\\bREWARDS?\\b", "\\bFUEL\\b", "\\bPOINTS\\b", "\\bMEMBER(SHIP)?\\b", "\\bSTORE\\b", "\\bCASHIER\\b", "\\bMANAGER\\b", "\\bRECEIPT\\b", "\\bREF(ERENCE)?\\s*#?",
        "\\bTERMINAL\\b", "\\bTRANS(ACTION)?\\b", "\\bST#", "\\bOP#", "\\bTE#", "\\bTR#", "\\bTC#", "\\bTCH?\\b#", "\\bCHIP\\b", "\\bPIN\\b", "\\bSWIPED\\b", "\\bAID\\b", "\\bARQC\\b", "\\bTVR\\b",
        "WWW\\.", "\\.COM", "\\bHTTP", "\\bPHONE\\b", "\\bTEL\\b", "\\bOPEN\\b", "\\bHOURS\\b", "\\bSELF[- ]?CHECK", "\\bREGISTER\\b", "\\bLANE\\b", "\\bBARCODE\\b", "\\bVOID\\b", "\\bREFUND\\b", "\\bRETURN",
        "\\bRETURNS?\\b", "\\bPRICE\\b", "\\bREGULAR\\b", "\\bORIGINAL\\b", "\\bPAYMENT\\b", "\\bAMOUNT\\b", "\\bPURCHASE\\b", "\\bORDER\\b", "\\bDELIVERY\\b", "\\bSERVICE\\b", "\\bTIP\\b", "\\bGRATUITY\\b",
        "\\bVISIT\\b", "\\bFEEDBACK\\b", "\\bCALL\\b", "\\bPLEASE\\b", "\\bRETAIN\\b", "\\bCUSTOMER\\b", "\\bCOPY\\b", "\\bACCT\\b", "\\bACCOUNT\\b", "\\bAPP\\b", "\\bDOWNLOAD\\b",
    ).map { Regex(it) }

    val storeNames: List<String> = listOf(
        "WALMART", "WAL-MART", "KROGER", "COSTCO", "WHOLESALE", "TARGET", "SAFEWAY", "ALDI", "TRADER JOE", "PUBLIX", "WHOLE FOODS", "SPROUTS", "HEB", "H-E-B", "MEIJER", "WEGMANS", "FOOD LION", "GIANT",
        "STOP & SHOP", "STOP&SHOP", "ALBERTSONS", "VONS", "RALPHS", "FRED MEYER", "SMITHS", "HY-VEE", "HYVEE", "SAMS CLUB", "SAM'S CLUB", "WINCO", "LIDL", "SHOPRITE", "WAWA", "SHEETZ", "CVS", "WALGREENS", "DOLLAR",
        "FAMILY DOLLAR", "SUPERCENTER", "MARKET", "GROCERY", "SUPERMARKET", "FOODS", "PHARMACY",
    )

    private val streetWords = Regex("\\b(ST|STREET|AVE|AVENUE|RD|ROAD|BLVD|HWY|HIGHWAY|DR|DRIVE|LN|LANE|WAY|PKWY|CT|CIR|SUITE|STE)\\b\\.?")
    val addressLike = Regex("^\\d{1,6}\\s+[A-Z0-9 .]+\\b(ST|STREET|AVE|AVENUE|RD|ROAD|BLVD|HWY|HIGHWAY|DR|DRIVE|LN|PKWY|CIR|WAY)\\b.*")
    val cityStateZip = Regex(".*\\b[A-Z]{2}\\s+\\d{5}(-\\d{4})?\\b.*")
    val phone = Regex("\\(?\\b\\d{3}\\)?[-. ]\\d{3}[-. ]\\d{4}\\b")
    val date = Regex("\\b\\d{1,2}[/-]\\d{1,2}[/-]\\d{2,4}\\b|\\b\\d{1,2}:\\d{2}(:\\d{2})?\\s*(AM|PM)?\\b|\\b\\d{4}-\\d{2}-\\d{2}\\b")

    /** Words that make us confident the (expanded) token is a real food word. */
    val foodWords: Set<String> = (
        "tomatoes tomato crushed diced whole peeled sauce paste puree chicken breast thighs thigh wings drumsticks beef steak roast ground pork bacon sausage ham turkey lamb salmon tuna shrimp cod tilapia fish " +
            "milk cream butter cheese cheddar mozzarella parmesan swiss feta ricotta yogurt eggs egg margarine buttermilk half sour " +
            "bread bagels bagel tortillas buns rolls baguette pita naan flour sugar salt pepper rice pasta spaghetti penne macaroni noodles lasagna oats oatmeal cereal granola crackers chips cookies " +
            "onion onions garlic potato potatoes carrots carrot celery broccoli cauliflower spinach lettuce romaine kale cabbage cucumber zucchini squash mushrooms peppers pepper jalapeno avocado corn peas beans bean " +
            "apples apple bananas banana oranges orange lemons lemon limes lime grapes strawberries blueberries raspberries berries peaches pears mango pineapple watermelon cilantro parsley basil thyme oregano rosemary ginger " +
            "oil olive vegetable canola vinegar honey syrup jam jelly peanut butter mayonnaise mustard ketchup salsa soy broth stock coconut almonds walnuts pecans nuts raisins chickpeas lentils " +
            "juice coffee tea water soda wine beer cinnamon cumin paprika chili powder vanilla extract baking yeast cocoa chocolate frozen fresh dried canned organic green red yellow black white brown sweet shredded sliced grated " +
            "tofu hummus pickles olives capers tahini sriracha ranch dressing seasoning spice cornstarch breadcrumbs panko stuffing gravy bouillon"
        ).split(' ').toSet()

    private val frozenWords = setOf("frozen", "ice", "popsicle", "sorbet", "gelato", "icecream")
    private val fridgeWords = setOf(
        "milk", "cream", "butter", "cheese", "cheddar", "mozzarella", "parmesan", "feta", "ricotta", "yogurt", "eggs", "egg", "chicken", "beef", "pork", "bacon", "sausage", "ham", "turkey",
        "salmon", "shrimp", "fish", "tofu", "hummus", "lettuce", "spinach", "romaine", "kale", "cilantro", "parsley", "basil", "mushrooms", "deli", "juice", "buttermilk", "tortillas", "steak", "lamb", "cod", "tilapia", "berries", "strawberries", "blueberries", "raspberries", "grapes", "celery", "broccoli", "cauliflower", "cucumber", "zucchini", "carrots", "salsa", "dough", "pickles",
    )
    private val spiceWords = setOf(
        "cumin", "paprika", "oregano", "thyme", "rosemary", "cinnamon", "nutmeg", "turmeric", "cayenne", "seasoning", "spice", "spices", "cloves", "allspice", "coriander", "bay", "saffron",
        "salt", "peppercorns", "flakes", "garlic powder", "onion powder", "chili powder", "curry", "sage", "dill", "cardamom", "ginger powder",
    )

    /** Shelf-stable snacks that mention a fridge word ("sunchips harvest cheddar"). */
    private val shelfSnackWords = setOf("chips", "sunchips", "crackers", "cracker", "cookies", "cereal", "popcorn", "smartfood", "pretzels", "snack", "snacks")

    fun guessLocation(name: String): PantryLocation {
        val words = name.lowercase().split(' ', '-').filter { it.isNotBlank() }.toSet()
        if (words.any { it in frozenWords }) return PantryLocation.FREEZER
        if ("powder" in words || "dried" in words || "ground" in words && words.any { it in spiceWords }) return PantryLocation.SPICES
        if (words.any { it in spiceWords } || (name.lowercase().contains("black pepper"))) return PantryLocation.SPICES
        if (words.any { it in shelfSnackWords }) return PantryLocation.PANTRY
        if (words.any { it in fridgeWords }) return PantryLocation.FRIDGE
        return PantryLocation.PANTRY
    }

    @Suppress("unused") internal val streetRegex = streetWords
}
