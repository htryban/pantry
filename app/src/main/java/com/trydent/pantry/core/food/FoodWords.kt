package com.trydent.pantry.core.food

/** Correctly spelled singular words that [Typo] must leave alone and may correct towards. */
internal object FoodWords {
    /** Other accepted spellings -> the one used for matching. */
    val SPELLINGS: Map<String, String> = mapOf(
        "chilli" to "chili", "chile" to "chili", "chily" to "chili", "chilly" to "chili", "chillie" to "chili",
        "yoghurt" to "yogurt", "whisky" to "whiskey", "chickory" to "chicory", "haloumi" to "halloumi",
        "fettucine" to "fettuccine", "linguini" to "linguine", "barbeque" to "barbecue", "donut" to "doughnut",
        "veggie" to "vegetable", "soya" to "soy", "cooky" to "cookie", "browny" to "brownie",
        "flakey" to "flaky", "smoothy" to "smoothie", "matza" to "matzo", "asafetida" to "asafoetida",
        "pollack" to "pollock",
    )

    private const val PRODUCE = """
        acai acorn alfalfa apple apricot artichoke arugula asparagus aubergine avocado banana bamboo basil bean beansprout beet
        beetroot bell berry bitter blackberry blackcurrant blueberry bok boysenberry breadfruit broccoli broccolini brussel
        burdock butternut cabbage cactus cantaloupe capsicum carambola cardoon carrot cassava cauliflower celeriac celery chard
        chayote cherimoya cherry chervil chicory chickory chili chile chilli chive choy cilantro citron clementine cloudberry
        coconut collard coriander corn courgette cranberry cress cucumber currant daikon damson dandelion date delicata dill
        dragonfruit durian edamame eggplant elderberry elderflower endive escarole fennel fenugreek fiddlehead fig frisee
        galangal garlic gherkin ginger gooseberry gourd grape grapefruit green guava habanero hearts honeydew horseradish
        huckleberry jackfruit jalapeno jicama jujube kabocha kaffir kale kiwi kohlrabi kumquat lavender leaf leek lemon
        lemongrass lettuce lime lingonberry longan loquat lotus lovage lychee mache mandarin mango mangosteen marjoram marrow
        melon microgreen mint mizuna morel mulberry mushroom mustard nasturtium nectarine nettle nopale okra olive onion
        orange oregano papaya parsley parsnip passionfruit pawpaw pea peach pear pepper peppercorn pepperoncini perilla
        persimmon physalis pineapple plantain plum plumcot pluot poblano pomegranate pomelo porcini portobello potato
        prune pumpkin purslane quince radicchio radish raisin rambutan rapini raspberry redcurrant rhubarb romaine rosemary
        rutabaga sage salsify samphire satsuma savory serrano shallot shiitake shishito shiso sorrel soursop spinach sprout
        squash starfruit strawberry sultana sumac swede sweetcorn tamarillo tamarind tangelo tangerine tarragon tarocco
        taro thyme tomatillo tomato truffle turmeric turnip ugli verbena wakame wasabi watercress watermelon yam yuzu zucchini
        cremini chanterelle enoki oyster maitake scallion spaghetti anaheim fresno cayenne chipotle ancho guajillo pasilla
        aleppo gochugaru scotch bonnet kalamata castelvetrano roma campari heirloom beefsteak vidalia fingerling russet yukon
        granny smith honeycrisp gala fuji meyer seville navel cara blood lychees kiwifruit bosc anjou concord medjool
    """

    private const val PROTEIN = """
        anchovy andouille bacon barramundi bass beef bison boar bone branzino bratwurst bresaola brisket broiler burger
        calamari capon carne carnitas carp catfish caviar char chateaubriand chicken chorizo chop chuck clam cod conch corned
        cornish cotechino crab crawfish crayfish cutlet cuttlefish deli drumstick duck eel egg escargot fillet filet fish flank
        flounder foie frankfurter game gammon gizzard goat goose grouper grouse guanciale haddock hake halibut ham hanger heart
        herring hock hotdog kidney kielbasa kingfish lamb langoustine lardon leg liver lobster loin mackerel mahi marlin meat
        meatball mignon mince monkfish mortadella mullet mussel mutton neck octopus offal oxtail pancetta partridge pastrami
        pate patty pepperoni perch pheasant pig pigeon pike pollock pompano porchetta pork porterhouse poultry prawn prosciutto
        quail rabbit ribeye rib roast roe rump salami salmon sardine sausage scallop scampi seafood shank shellfish shoulder
        shrimp sirloin skate skirt smelt snail snapper sole spam spareribs sprat squab squid steak sturgeon surimi sweetbread
        swordfish tenderloin tender thigh tilapia tongue tripe trotter trout tuna turbot turkey veal venison walleye whitefish
        whiting wing yellowtail breast saucisson soppressata coppa capicola lox nduja bangers picanha tritip tofu tempeh seitan
        falafel natto yuba
    """

    private const val DAIRY = """
        asiago bocconcini boursin brie burrata butter buttermilk camembert casein cheddar cheese chevre colby comte cotija
        cottage cream creme curd custard dairy edam emmental eggnog feta fontina fraiche fromage ghee gorgonzola gouda grana
        gruyere halloumi haloumi havarti jarlsberg kefir labneh lactose limburger manchego margarine mascarpone milk
        monterey jack mozzarella muenster neufchatel padano paneer parmesan parmigiano reggiano pecorino provolone quark queso
        raclette reblochon ricotta romano roquefort scamorza skyr sorbet gelato stilton taleggio velveeta whey yogurt yoghurt
        yolk white gelato icecream mozzarellas oaxaca fresco
    """

    private const val PANTRY = """
        adobo agar agave aioli ale allspice almond amaranth amaretto amchur anise annatto applesauce arak arborio arrowroot
        asafoetida bagel baguette baharat baking barbecue barbeque barley basmati batter bay bechamel beer berbere besan
        bicarb bicarbonate biga biscotti biscuit bitters bonito borlotti bouillon bourbon bran brandy bread breadcrumb
        breadstick brine brioche broth brownie buckwheat bulgur bun burrito butterscotch cacao cacciatore cajun cake calvados
        campanelle candy cane cannellini cannelloni canola capellini caper caramel caraway cardamom carob cashew cassis
        catsup cavatappi cavatelli cereal challah champagne chapati chestnut chia chickpea chimichurri chip chocolate chowder
        churro chutney ciabatta cider cinnamon citric clove cocoa cocktail coffee cognac cola compote conchiglie concentrate
        condiment confectioner confit consomme cookie cordial cornbread cornflake cornflour cornmeal cornstarch couscous
        cracker cranberries crepe crisp crispbread croissant crostini crouton crumb crumpet crust cumin cupcake curacao curry
        dal dashi demerara dextrose dhal dijon ditalini dough doughnut dressing dripping duxelles eclair emmer enchilada
        espresso essence extract fajita farfalle farina farro faro fennel fettuccine fettucine fig filo fish five flan
        flatbread flax flaxseed flour focaccia fondant fondue freekeh frosting fructose fudge furikake fusilli galette
        ganache garam garbanzo gelatin gemelli genmai gin ginger gingerbread gingersnap glaze glucose gluten gnocchi
        gochujang gomasio graham grain granola grappa gravy grenadine grits guacamole guar gum halva harissa hazelnut hemp
        herb hing hoisin hominy honey horchata hummus icing injera isomalt jaggery jam jasmine jelly jerky juice juniper
        kahlua kamut kasha kataifi ketchup kimchi kinako kirsch kombu kombucha ladyfinger lager lard lasagna lasagne lavash
        lecithin lemonade lentil licorice limoncello linguine linguini linseed liqueur liquor macadamia macaroni mace
        madeira malt maltose manicotti maple maraschino marinade marinara marmalade marmite marsala marshmallow marzipan
        masa masala matcha matzo mayo mayonnaise meringue mesquite mezcal millet mirin miso mix molasses mole muesli muffin
        mung muscovado naan nacho nectar nigella noodle nori nougat nut nutella nutmeg oat oatmeal oil orecchiette orzo
        ouzo paccheri pancake panettone panko pappardelle paprika paratha passata pasta paste pastina pastry peanut pecan
        pectin pepitas pernod pesto phyllo picante piccalilli pickle pie pierogi pilaf pine pinto piri pistachio pita pizza
        polenta pomace ponzu popcorn poppadom poppy porridge port potsticker powder praline preserve pretzel prosecco
        pudding puff pulse pumpernickel puree quiche quinoa raisin ramen ranch ras ravioli relish remoulade rennet rice
        rigatoni risotto roll rosewater rotelle rotini roux rub rum rusk rye saffron sago sake salsa salt sambal sambuca
        sanding sassafras sauce sauerkraut sazon schmaltz schnapps scone seaweed seed seitan semolina sesame shallot shawarma
        sherry shirodashi shortbread shortcrust shortening shoyu soba soda sofrito sorghum soup sourdough soy spaetzle
        spelt spice spread sprinkle sriracha starch stevia stock stout strudel stuffing succotash suet sugar sunflower
        sushi sweetener syrup tabasco tabbouleh taco tagine tagliatelle tahini tajin tamale tamari tandoori tapenade tapioca
        tarama tart tartar tartlet tea teff tempura tequila teriyaki thickener toast toffee tonic topping tortellini
        tortelloni tortilla tostada treacle triticale trifle truffle tteokbokki tzatziki udon umeboshi unagi vanilla vegan
        vegemite vermicelli vermouth vinaigrette vinegar vodka wafer waffle walnut water wheat whiskey whisky wine wonton
        wrap wrapper xanthan yeast yerba yolk zaatar zest ziti zwieback amaro campari chartreuse aperol pastis sangria cava
        crackling croquette empanada gyoza dumpling samosa pakora bhaji pierogies arepa pupusa tteok mochi daifuku boba
        jajangmyeon doenjang ssamjang dashida shichimi togarashi kewpie worcestershire vegeta maggi nutritional nootch
        pepita sambar rasam chaat ajwain amla jaggery kokum curcuma mahlab mastic nigari carrageenan inulin psyllium
        linseed quinoa bulghur burghul moghrabieh ptitim fregola trofie strozzapreti casarecce radiatore bucatini paccheri
        cellentani fideo gemelli mafalda lumache mostaccioli anelli acini stelline alphabet bowtie angel hair shell elbow
        penne rigate lumaconi pici chitarra
    """

    /** Recipe and grocery words that are not foods but must not be mistaken for typos of one. */
    private const val OTHER = """
        a about active added additional adjust after again aged almost also alternate american an and any apart approximately
        aromatic asian assorted at authentic baby back bag baked bakery bar basic basting bbq beaten best better big bite
        bitesize bits black blanched blend blended block blue boil boiled boiling boneless both bottle bottled bought bowl
        box boxed braised brand breaded brewed broiled browned browning brushing bulk bunch by calabrian can canned carton
        cases chargrilled cheap cheesy chilled chinese choice chopped chunk chunks chunky classic clean cleaned clear close
        coarse coarsely coated cold color colour combined condensed container cooked cooking cool cooled cored country couple
        cover cracked creamed creamy crinkle crisped crispy cross crosswise crumbled crumbly crunchy crushed crusty cube
        cubed cubes cuban cup cured cut dark dash day deboned decorating deep defrosted dehydrated deseeded desired deveined
        diagonal diagonally diced diet dipping discarded dissolved distilled divided double drained dried drizzle drizzling
        drop dry dusting each ear easy enough envelope equal evaporated extra farm favorite favourite fermented fine finely
        finger firm firmly five flake flaked flakes flaky flat flavor flavored flavour floret fluid foot for four free freeze
        french fresh freshly fried from frozen fruit fry frying full fun garden garlicky garnish gas gently german girl gluten
        gold golden good gourmet gram granulated grape grated greased great greek grilled grilling grind grocery ground
        half halved hand handful hard head healthy heaping heat heated heavy hickory himalayan hollow home homemade hot house
        husk ice iced idaho if in inch indian inside instant iodized italian japanese jar jarred jumbo just kitchen knob korean
        kosher large last lean leftover length lengthwise less level light lightly like liquid liter litre little loaf long
        loose loosely low lukewarm mandoline marinated marinating mashed matchstick mature mayan mediterranean medium melted
        mexican mild mini minced mixed mixture moist monterrey more natural needed neutral new no non nonfat nonstick note
        nut of off old on one only optional or organic original other ounce outer overnight pack package packaged packed
        packet pan part partially party pat patted peel peeled per petite pickled pickling piece pieces pinch pink pint
        pitted plain plant plate plus poached portion pound pouch powdered pre preferably preferred premium prepared preserved
        press pressed protein pure purple purpose quality quart quarter quartered quick ready real red reduced refined
        refrigerated regular rehydrated removed reserved rind ring rinsed ripe roasted rolled rolls room rough roughly round
        royal rubbed salted salt sauteed scalded scant scoop scored scraped scrubbed seared season seasoned seasoning seed
        seeded seedless segment semi separated serve serving set shape shaped shaved shaving sharp sheet shoot short shred
        shredded shucked side sifted simmering sized size skin skinless skinned slab slice sliced slicing slightly sliver
        slivered small smashed smoked smooth snap snipped snow soaked sodium soft softened solid some sour spanish sparkling
        sparking special speciality spiced spicy spiralized splash split spoon sprayed spring sprig squeezed stale stalk
        star steam steamed steel stem stemmed stewed stick sticky stiff stone store stoned strained string strip strong
        stuffed style sturdy substitute such sun super supreme swedish sweet sweetened swiss table tablespoon tail tart taste
        tasty tbsp teaspoon temperature tender tenderized tex thai thawed the thick thickened thickly thin thinly thread three
        tin tinned tiny tip to toasted tobacco too top torn tossed total tough traditional trim trimmed triple tsp tube turkish
        twist two type uncooked uncured undrained unflavored unflavoured unpeeled unrefined unsalted unsweetened unwaxed use
        used using valley variety vegan vegetable vegetarian very vietnamese virgin washed warm warmed water waxy weight well
        whipped whipping white whole wholegrain wholemeal wholewheat wide wild with without wood work yellow young your
        zested juiced halves bits bite pieces leaves loaves baker butcher counter market value bonus family fancy select
        choice grade angus kobe wagyu organics naturals brand mills farms foods kitchen original classic signature simple
        friendly lite zero original bone skin skillet oven stove grill micro microwave freezer fridge pantry spice rack
        bouquet garni herbes provence five spice pumpkin allspice mixed candied crystallized glace maraschino marinated
        sundried stewed refried rainbow tricolor tricolour shoestring crinkle waffle hash tots fries chips crisps nuggets
        fingers bites poppers kebab skewer burger slider sandwich sub hoagie wraps salad slaw dip dipper snack mixer meal
        dinner lunch breakfast dessert treat drink beverage smoothie shake juice punch soda water sparkling tonic seltzer
        lemonade limeade orangeade cordial squash concentrate powder granules flakes pellets drops liquid gel spray paste
        puree pulp skins peels seeds nibs kernels hulls germ meal flour starch fiber fibre
    """

    /** Common words from recipes that sit one or two letters from a food, and foods that sit that close to another. */
    private const val LOOKALIKES = """
        brown whisk cassata brass scape coley bream linguica mocha savor savoy remove bring stirring reserve squeeze garnished
        sprinkled there shaking check strainer divide start loosen combine refrigerator place blender flame saute scrape speed
        reduce rubber least chill layer starchy bottomed desire brothy moisture absorbed absorb preheat transfer continue
        heated heating cooled chilled stirred frying simmer simmering boiling melting whisking mixing coating covered uncovered
        discard remaining remainder reserved prepare spread drain drained rinse pound pounded slicing chopping season serves
        yield minute minutes second seconds hour hours about until before while still steam skewer rolling rounds round
        abalone ackee ajvar aioli arame arepa basa belacan bhatura bottarga boudin bream callaloo chamoy chermoula cockle
        doubanjiang dosa dulse feijoa gailan gremolata guanabana haggis hijiki huarache idli ikura jamon kailan kaniwa
        karela komatsuna kulcha lardo longaniza lucuma luffa mamey marash masarepa masago medlar mimolette mirabelle
        muhammara mulse panela paratha pho piloncillo piment pistou puri ramp requeson romesco rooibos rouille salsify
        sansho sapote scrapple sencha silan sloe sobrasada sopes stracciatella sucanat tatsoi terasi tinda tlayuda tobiko
        toum turbinado uni urfa verjuice verjus wensleydale winkle whelk zhug skhug cheshire leicester gloucester
        lancashire genmaicha szechuan sichuan peri espelette chaource reblochon guanabana
    """

    private val WHITESPACE = Regex("\\s+")

    val VOCABULARY: Set<String> =
        listOf(PRODUCE, PROTEIN, DAIRY, PANTRY, OTHER, LOOKALIKES).flatMap { it.trim().split(WHITESPACE) }.toSet() +
            SPELLINGS.keys + SPELLINGS.values
}
