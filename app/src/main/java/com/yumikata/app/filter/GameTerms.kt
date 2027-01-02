package com.yumikata.app.filter

/**
 * Terminología común de menús, inventarios y combate, válida en cualquier juego. Solo se usa cuando la
 * etiqueta entera se entiende («Status», «Iron Axe +2»; no «check your status»): ahí el motor no tiene
 * contexto y suele equivocarse. El glosario de la persona manda siempre sobre ella.
 *
 * Tres pasos: las etiquetas hechas ([TERMS]), las palabras con varios sentidos, que decide lo que hay en la
 * pantalla ([SENSES]), y los nombres compuestos, que se arman con el orden y la concordancia del español.
 */
object GameTerms {

    /** De qué trata una pantalla, según las etiquetas que se reconocen en ella. */
    private enum class Topic { ITEMS, COMMANDS, STATS, PEOPLE, BODY }

    /** La traducción de [label], o nulo si no se conoce entera. */
    fun find(label: String): String? {
        val text = key(label)
        TERMS[text]?.let { return it.substringBefore('|') }
        SENSES[text]?.let { return sense(it) }
        val (name, count) = COUNT.matchEntire(text)?.destructured ?: return null
        val out = TERMS[name]?.substringBefore('|') ?: SENSES[name]?.let(::sense)
            ?: compose(name).takeIf { name !in GIVEN_NAMES || Topic.ITEMS in topics } ?: return null
        return if (count.isEmpty()) out else "$out ${label.trim().takeLast(count.length)}"
    }

    /** Si [label] es una etiqueta hecha: no vale para dos opciones distintas, una sobre otra. */
    fun isFixed(label: String): Boolean = key(label) in TERMS

    /** Si [word] es de menús y no un nombre de persona. «Crystal» o «Rod» sí pueden serlo. */
    fun isKnown(word: String): Boolean = key(word).let { it in TERMS || it in SENSES }

    /** Una forma breve que se entiende sola, para un botón en el que [translated], la de siempre, no cabe. */
    fun short(label: String, translated: String): String? =
        TERMS[key(label)]?.split('|')?.takeIf { it.size > 1 && it[0].equals(translated, ignoreCase = true) }?.get(1)
            ?.let { if (translated.none(Char::isLowerCase)) it.uppercase() else it }

    // ── Contexto ─────────────────────────────────────────────────────────

    private var session = ""
    @Volatile private var topics: List<Topic> = emptyList()

    /** De qué trata la pantalla que se acaba de leer. Si no dice nada, vale lo último que se supo en la misma sesión. */
    fun look(key: String, labels: List<String>) {
        val votes = labels.mapNotNull(::topic).groupingBy { it }.eachCount()
        if (votes.isNotEmpty() || key != session) topics = votes.entries.sortedByDescending { it.value }.map { it.key }
        session = key
    }

    private fun topic(label: String): Topic? {
        val text = key(label)
        if (text in SENSES) return null
        return TOPICS[text] ?: COUNT.matchEntire(text)?.let { m -> Topic.ITEMS.takeIf { m.groupValues[2].isNotEmpty() || compose(m.groupValues[1]) != null } }
    }

    /** El sentido que pide la pantalla; el que no lleva tema vale siempre, y si no hay ninguno decide el motor. */
    private fun sense(senses: Map<Topic?, String>): String? = topics.firstNotNullOfOrNull { senses[it] } ?: senses[null]

    // ── Nombres compuestos ───────────────────────────────────────────────

    /** «weathered iron sword» → «Espada de hierro desgastada»: lo que en inglés va más cerca del nombre va antes. */
    private fun compose(name: String): String? {
        // «ring of fire»: lo que sigue a «of» es un complemento más.
        val of = name.split(" of ")
        if (of.size == 2) return complement(of[1])?.let { c -> compose(of[0])?.let { "$it $c" } }
        val words = if (name.any { it.code >= 0x3040 }) japanese(name) else name.split(' ')
        if (words == null || words.size > 5) return null
        // El nombre puede tener dos palabras: «fishing rod».
        val size = (minOf(2, words.size) downTo 1).firstOrNull { noun(words.takeLast(it).joinToString(" ")) != null } ?: return null
        val (noun, plural) = noun(words.takeLast(size).joinToString(" "))!!
        val first = noun.substringBefore(' ')
        val feminine = first in FEMININE || first !in MASCULINE && FEMININE_ENDS.any(first.removeSuffix("s")::endsWith)
        val many = plural || first.endsWith("s") && first !in setOf("arnés")
        val before = words.dropLast(size)
        val rest = when {
            before.size == 2 -> pair(before.joinToString(" "))
            else -> null
        } ?: before.asReversed().map { MODIFIERS[it] ?: owner(it) ?: complement(it) ?: mineral(it).takeIf { first in MINERAL } ?: return null }
        val out = (listOf(if (plural) plural(noun) else noun) + rest.map { agree(it, feminine, many) }).joinToString(" ")
        return out.replaceFirstChar { it.uppercase() }
    }

    /**
     * «Wasser Wheat» que vuelve como «Wasser Trigo»: el motor no conocía la primera palabra y la dejó igual, así que es el nombre de
     * alguien o de un sitio. Nulo si [translated] no es eso.
     */
    fun ofName(label: String, translated: String): String? {
        val words = label.trim().split(SPACES)
        val name = words[0]
        if (words.size !in 2..3 || !name[0].isUpperCase() || name.length < 3 || !name.all(Char::isLetter)) return null
        if (translated.trim().trimEnd('.').split(SPACES).none { it.equals(name, ignoreCase = true) }) return null
        val low = name.lowercase()
        if (low in MODIFIERS || noun(low) != null || low in SENSES || low in TERMS) return null
        return compose(key(words.drop(1).joinToString(" ")))?.let { "$it de $name" }?.let { if (label.none(Char::isLowerCase)) it.uppercase() else it }
    }

    /**
     * [label] con la única letra que falta o se confundió con otra parecida: solo si la etiqueta entera se entiende así y no hay otra
     * palabra posible. Ni palabras cortas, ni cifras, ni una palabra suelta, que puede ser un nombre.
     */
    fun repair(label: String): String? {
        val words = label.split(' ')
        if (words.size !in 2..5 || label.any { !it.isLetter() && it != ' ' }) return null
        val odd = words.singleOrNull { w -> w.lowercase().let { it !in VOCABULARY && noun(it) == null } }?.takeIf { it.length >= 5 } ?: return null
        val word = VOCABULARY.filter { mayRead(it, odd.lowercase()) }.singleOrNull() ?: return null
        val as_ = if (odd.none(Char::isLowerCase)) word.uppercase() else if (odd[0].isUpperCase()) word.replaceFirstChar { it.uppercase() } else word
        return words.joinToString(" ") { if (it === odd) as_ else it }.takeIf { compose(key(it)) != null }
    }

    /** Si [word] mal leída puede dar [read]: una letra menos, o una por otra de la misma forma. */
    private fun mayRead(word: String, read: String): Boolean {
        val at = word.zip(read).indexOfFirst { (a, b) -> a != b }.let { if (it < 0) minOf(word.length, read.length) else it }
        return when (word.length - read.length) {
            1 -> word.removeRange(at, at + 1) == read
            0 -> at < word.length && word.drop(at + 1) == read.drop(at + 1) && ALIKE.any { word[at] in it && read[at] in it }
            else -> false
        }
    }

    private val ALIKE = listOf("iltjf", "ceo", "hnmru", "vuy", "bh", "gq")

    private val VOCABULARY by lazy { (NOUNS.keys + MODIFIERS.keys + OWNERS.keys + SENSES.keys).filterTo(HashSet()) { w -> w.all { it in 'a'..'z' } } }

    /** «fishing rod case»: dos palabras que juntas son un solo objeto. */
    private fun pair(words: String): List<String>? = NOUNS[words]?.let { listOf("de $it") }

    /** Un objeto que acompaña a otro: «shell pearl» → «de concha». Los adjetivos no valen. */
    private fun complement(word: String): String? =
        MODIFIERS[word]?.takeIf { it.startsWith("de ") } ?: noun(word)?.let { (n, many) -> "de " + if (many) plural(n) else n }

    /** Los minerales inventados acaban igual en los dos idiomas: «amatite» → «amatita». */
    private fun mineral(word: String): String? =
        if (word.length > 6 && word.endsWith("ite") && word !in NOT_MINERAL) "de " + word.dropLast(1) + "a" else null

    private fun noun(word: String): Pair<String, Boolean>? {
        NOUNS[word]?.let { return it to false }
        if (!word.endsWith("s")) return null
        val single = listOf(word.dropLast(1), word.removeSuffix("es"), word.removeSuffix("ies") + "y", word.removeSuffix("ves") + "f", word.removeSuffix("ves") + "fe")
        return single.firstNotNullOfOrNull { NOUNS[it] }?.let { it to true }
    }

    private fun plural(noun: String): String {
        val first = noun.substringBefore(' ')
        return many(first) + noun.drop(first.length)
    }

    private fun many(word: String) = when {
        word.endsWith("s") -> word
        word.last() in "aeiouáéó" -> word + "s"
        word.length > 2 && word.endsWith('n') && word[word.length - 2] in ACCENTED ->
            word.dropLast(2) + "aeiou"[ACCENTED.indexOf(word[word.length - 2])] + "nes"
        word.endsWith("z") -> word.dropLast(1) + "ces"
        else -> word + "es"
    }

    private fun agree(modifier: String, feminine: Boolean, many: Boolean): String {
        // El punto marca lo que tampoco cambia: «Modo foto».
        if (modifier.startsWith("de ") || modifier.endsWith(".")) return modifier.removeSuffix(".")
        val first = modifier.substringBefore(' ')
        val gendered = if (feminine && first.endsWith("o")) first.dropLast(1) + "a" else if (feminine && first.endsWith("or") && first !in setOf("mayor", "menor", "superior", "inferior")) first + "a" else first
        return (if (many) many(gendered) else gendered) + modifier.drop(first.length)
    }

    /** 鉄の剣 → 鉄, 剣. Nulo si queda algo que no se conoce. */
    private fun japanese(name: String): List<String>? {
        val out = ArrayList<String>()
        var at = 0
        while (at < name.length) {
            if (out.isNotEmpty() && name[at] == 'の') { at++; continue }
            val end = (name.length downTo at + 1).firstOrNull { name.substring(at, it).let { w -> w in NOUNS || w in MODIFIERS } } ?: return null
            out += name.substring(at, end)
            at = end
        }
        return out
    }

    /** Lo que acompaña a un objeto en una lista: «×3», «+2», «(5)». */
    private val COUNT = Regex("(.+?)\\s*([x×+]\\s?\\d{1,4}|\\(\\d{1,4}\\))?")

    /** El apóstrofo llega como lo lea cada motor: «’», «`», o separado de su palabra. */
    private fun key(s: String) = s.trim().trimEnd(':', '：').lowercase().replace(SPACES, " ").let { k ->
        if (k.none { it in "'’‘`´ʼ" }) k else k.replace(APOSTROPHE, "'")
    }

    private val APOSTROPHE = Regex(" ?[’‘`´ʼ'] ?(?=s\\b)|[’‘`´ʼ]")

    private val SPACES = Regex("\\s+")

    private fun table(text: String): Map<String, String> = text.lineSequence().flatMap { it.trim().split(';') }.filter { '=' in it }
        .associate { it.substringBefore('=') to it.substringAfter('=') }

    /** Palabras que significan cosas distintas según la pantalla. */
    private val SENSES: Map<String, Map<Topic?, String>> = table("""
        staff=ITEMS:Bastón,PEOPLE:Personal;party=:Grupo;save=:Guardar;skill=:Habilidad;chest=ITEMS:Cofre,BODY:Pecho;bow=ITEMS:Arco
        switch=COMMANDS:Cambiar,ITEMS:Interruptor;current=COMMANDS:Actual,STATS:Actual,ITEMS:Actual;ring=ITEMS:Anillo;club=ITEMS:Garrote
        back=BODY:Espalda,:Volver;match=COMMANDS:Partida;charge=COMMANDS:Cargar,STATS:Carga
        block=COMMANDS:Bloquear,STATS:Bloqueo,ITEMS:Bloque;guard=:Defender;rest=:Descansar;log=:Registro;key=ITEMS:Llave,COMMANDS:Tecla
        mail=ITEMS:Cota de malla,COMMANDS:Correo;head=BODY:Cabeza;hands=BODY:Manos;arms=BODY:Brazos;legs=BODY:Piernas;feet=BODY:Pies;body=BODY:Cuerpo
        point=STATS:Punto;points=STATS:Puntos;power=STATS:Poder;will=STATS:Voluntad;spirit=STATS:Espíritu;mind=STATS:Mente;fire=ITEMS:Fuego,STATS:Fuego,COMMANDS:Disparar
        order=COMMANDS:Orden;rank=STATS:Rango;type=COMMANDS:Tipo,ITEMS:Tipo;case=ITEMS:Estuche;draw=COMMANDS:Desenfundar;aim=COMMANDS:Apuntar;run on=COMMANDS:Correr;roll=COMMANDS:Rodar;mount=COMMANDS:Montar
        cast=PEOPLE:Reparto,COMMANDS:Lanzar;spring=ITEMS:Muelle;hide=ITEMS:Piel,COMMANDS:Ocultar;shell=ITEMS:Concha,BODY:Caparazón;scale=ITEMS:Escama,COMMANDS:Escala;seal=ITEMS:Sello,COMMANDS:Sellar;bat=ITEMS:Bate;pickaxe=ITEMS:Pico;pick=ITEMS:Pico;bar=ITEMS:Barra;kit=ITEMS:Kit
    """).mapValues { (_, v) -> v.split(',').associate { s -> Topic.entries.firstOrNull { it.name == s.substringBefore(':') } to s.substringAfter(':') } }

    /** Etiquetas que dicen de qué trata la pantalla. */
    private val TOPICS: Map<String, Topic> = listOf(
        Topic.ITEMS to "weapon,weapons,armor,armour,armors,item,items,inventory,equipment,gear,bag,storage,shop,buy,sell,materials,consumables,accessories,key items,craft,crafting,equip,unequip," +
            "武器,防具,アイテム,どうぐ,道具,持ち物,装備,そうび,素材",
        Topic.COMMANDS to "confirm,cancel,accept,close,exit,menu,options,settings,continue,new game,load game,load,select,next,previous,help,details,sort,resume,quit,controls,audio,graphics,language," +
            "photo mode,jump,run,dash,dodge,interact,event log,world map,map,決定,戻る,キャンセル,設定,セーブ,ロード",
        Topic.STATS to "attack,defense,defence,strength,agility,vitality,intelligence,luck,speed,dexterity,accuracy,evasion,stats,status,critical,攻撃力,防御力,すばやさ,素早さ,ちから",
        Topic.PEOPLE to "director,producer,programmer,programmers,designer,artist,artists,composer,credits,executive producer,special thanks,customers,visitors,employees,manager",
        Topic.BODY to "helmet,torso,gloves,boots,shoulders,waist,neck,wrists,finger,off hand,main hand,left hand,right hand,頭,腕,足",
    ).flatMap { (topic, words) -> words.split(',').map { it to topic } }.toMap()

    private val FEMININE_ENDS = listOf("a", "ión", "dad", "ud", "umbre")
    /** Los que no se delatan por la terminación. */
    private val FEMININE = setOf(
        "llave", "piel", "carne", "flor", "leche", "red", "sal", "miel", "nave", "torre", "sangre", "nuez", "raíz", "luz", "cruz", "hoz",
        "mano", "serpiente", "liebre", "nube", "nieve", "coliflor", "base", "fuente", "sartén", "col",
    )
    private val MASCULINE = setOf("mapa", "emblema", "aroma", "cometa", "planeta", "día", "guardia")
    private const val ACCENTED = "áéíóú"
    /** Solos pueden ser un personaje: valen como objeto si la pantalla es de objetos. */
    private val GIVEN_NAMES = setOf(
        "rose", "lily", "pearl", "ruby", "amber", "jade", "opal", "ivy", "fern", "clover", "olive", "ginger", "raven", "hawk", "fox", "wolf",
        "bear", "star", "ash", "coral", "sapphire", "emerald", "topaz", "garnet", "diamond", "crystal", "violet", "fig", "pepper",
    )
    /** Objetos que se nombran por su mineral. */
    private val MINERAL = setOf("mineral", "lingote", "cristal", "piedra", "fragmento", "polvo", "gema", "trozo", "núcleo")
    private val NOT_MINERAL = setOf("infinite", "favorite", "opposite", "definite", "satellite", "exquisite", "composite", "parasite", "dynamite", "graphite", "meteorite", "finite", "website")

    private val NOUNS: Map<String, String> = table("""
        slough=muda;sword=espada;longsword=espada larga;shortsword=espada corta;short sword=espada corta;long sword=espada larga;greatsword=espadón;great sword=espadón;blade=hoja;dagger=daga;knife=cuchillo
        axe=hacha;battle axe=hacha de batalla;battleaxe=hacha de batalla;hammer=martillo;warhammer=martillo de guerra;mace=maza;spear=lanza;lance=lanza;halberd=alabarda;scythe=guadaña;sickle=hoz
        staff=bastón;wand=varita;rod=vara;fishing rod=caña de pescar;bow=arco;longbow=arco largo;crossbow=ballesta;arrow=flecha;bolt=virote;whip=látigo;katana=katana;rapier=estoque;saber=sable;sabre=sable
        gun=pistola;pistol=pistola;rifle=rifle;shotgun=escopeta;revolver=revólver;cannon=cañón;grenade=granada;bomb=bomba;ammo=munición;bullet=bala;shield=escudo;buckler=broquel
        armor=armadura;armour=armadura;helmet=casco;helm=yelmo;hood=capucha;hat=sombrero;cap=gorra;crown=corona;mask=máscara;robe=túnica;cloak=capa;cape=capa;shirt=camisa;tunic=túnica;coat=abrigo;jacket=chaqueta
        gauntlets=guanteletes;gauntlet=guantelete;gloves=guantes;glove=guante;boots=botas;shoes=zapatos;sandals=sandalias;greaves=grebas;pants=pantalones;belt=cinturón;ring=anillo;amulet=amuleto;necklace=collar;earring=pendiente;bracelet=brazalete;talisman=talismán;charm=amuleto
        potion=poción;elixir=elixir;ether=éter;antidote=antídoto;medicine=medicina;herb=hierba;bandage=venda;food=comida;bread=pan;meat=carne;fish=pescado;apple=manzana;mushroom=champiñón;water=agua;milk=leche;honey=miel;egg=huevo;salt=sal
        ore=mineral;ingot=lingote;gem=gema;crystal=cristal;stone=piedra;wood=madera;leather=cuero;cloth=tela;bone=hueso;feather=pluma;fang=colmillo;claw=garra;scale=escama;hide=piel;pelt=piel;fur=piel;dust=polvo;shard=fragmento;fragment=fragmento;essence=esencia;soul=alma
        key=llave;map=mapa;book=libro;scroll=pergamino;letter=carta;note=nota;coin=moneda;torch=antorcha;lantern=farol;rope=cuerda;pickaxe=pico;shovel=pala;bucket=cubo;lockpick=ganzúa;chest=cofre;box=caja;bag=bolsa;pouch=bolsa;tools=herramientas;tool=herramienta;ticket=billete;medal=medalla;statue=estatua
        berry=baya;grape=uva;fruit=fruta;orange=naranja;lemon=limón;peach=durazno;pear=pera;banana=plátano;cherry=cereza;strawberry=fresa;blueberry=arándano;melon=melón;watermelon=sandía;coconut=coco;nut=nuez;walnut=nuez;chestnut=castaña;acorn=bellota;olive=aceituna;fig=higo
        vegetable=verdura;potato=papa;tomato=tomate;onion=cebolla;garlic=ajo;carrot=zanahoria;cabbage=col;lettuce=lechuga;pumpkin=calabaza;corn=maíz;wheat=trigo;rice=arroz;bean=frijol;pepper=pimienta;ginger=jengibre;flour=harina;sugar=azúcar;butter=mantequilla;cheese=queso;oil=aceite;wine=vino;beer=cerveza;juice=jugo;tea=té;coffee=café;soup=sopa;stew=estofado;cake=pastel;pie=tarta;cookie=galleta;candy=caramelo;sweet=dulce;chocolate=chocolate;jam=mermelada;salad=ensalada;sandwich=sándwich;snack=aperitivo;meal=comida;steak=filete;sausage=salchicha;bacon=tocino;ham=jamón;shrimp=camarón;crab=cangrejo;squid=calamar;salmon=salmón;trout=trucha;tuna=atún
        grass=hierba;flower=flor;rose=rosa;lily=lirio;orchid=orquídea;lotus=loto;sunflower=girasol;tulip=tulipán;petal=pétalo;leaf=hoja;leaves=hojas;branch=rama;twig=ramita;stick=palo;root=raíz;bark=corteza;seed=semilla;sprout=brote;sapling=retoño;thorn=espina;vine=enredadera;moss=musgo;fern=helecho;clover=trébol;ivy=hiedra;bamboo=bambú;cactus=cactus;pollen=polen;nectar=néctar;sap=savia;resin=resina;pine cone=piña de pino;plank=tablón;lumber=madera;firewood=leña;bush=arbusto;seaweed=alga
        dirt=tierra;soil=tierra;sand=arena;clay=arcilla;mud=barro;gravel=grava;rock=roca;boulder=roca;pebble=guijarro;sandstone=arenisca;limestone=caliza;marble=mármol;granite=granito;firestone=piedra de fuego;fairystone=piedra de hada;moonstone=piedra lunar;sunstone=piedra solar;gemstone=gema;whetstone=piedra de afilar;coal=carbón;charcoal=carbón;ash=ceniza;ember=ascua;amber=ámbar;ruby=rubí;sapphire=zafiro;emerald=esmeralda;topaz=topacio;amethyst=amatista;pearl=perla;opal=ópalo;garnet=granate;quartz=cuarzo;diamond=diamante;jewel=joya;jade=jade;coral=coral;meteorite=meteorito;nugget=pepita;metal=metal;scrap=chatarra;powder=polvo;gunpowder=pólvora
        shell=concha;turtle shell=caparazón de tortuga;tortoise shell=caparazón de tortuga;crab shell=caparazón de cangrejo;beetle shell=caparazón de escarabajo;insect shell=caparazón de insecto;beast shell=caparazón de bestia;monster shell=caparazón de monstruo;dragon shell=caparazón de dragón;egg shell=cáscara de huevo;eggshell=cáscara de huevo;nutshell=cáscara de nuez
        horn=cuerno;tusk=colmillo;tooth=diente;beak=pico;wing=ala;tail=cola;eye=ojo;ear=oreja;heart=corazón;skull=calavera;skin=piel;wool=lana;silk=seda;web=telaraña;spider web=telaraña;cobweb=telaraña;venom=veneno;blood=sangre;tear=lágrima;slime=baba;jelly=gelatina;antler=asta;mane=crin;paw=pata;tongue=lengua;brain=cerebro;carapace=caparazón
        beast=bestia;monster=monstruo;animal=animal;wolf=lobo;bear=oso;boar=jabalí;deer=ciervo;rabbit=conejo;fox=zorro;lion=león;tiger=tigre;horse=caballo;cow=vaca;pig=cerdo;sheep=oveja;goat=cabra;chicken=pollo;bird=pájaro;eagle=águila;hawk=halcón;raven=cuervo;crow=cuervo;owl=búho;snake=serpiente;lizard=lagarto;turtle=tortuga;frog=rana;toad=sapo;rat=rata;spider=araña;scorpion=escorpión;insect=insecto;bug=bicho;ant=hormiga;bee=abeja;butterfly=mariposa;moth=polilla;beetle=escarabajo;dragonfly=libélula;firefly=luciérnaga;worm=gusano;snail=caracol;shark=tiburón;whale=ballena;octopus=pulpo;goblin=duende;ghost=fantasma;demon=demonio;troll=trol;giant=gigante;fairy=hada;phoenix=fénix;golem=gólem;griffin=grifo;unicorn=unicornio;wyvern=guiverno
        cotton=algodón;linen=lino;thread=hilo;string=cuerda;yarn=hilo;fabric=tela;ribbon=cinta;button=botón;needle=aguja;nail=clavo;screw=tornillo;gear=engranaje;wire=alambre;pipe=tubo;chain=cadena;hook=gancho;spring=muelle;plate=placa;part=pieza;parts=piezas;machine=máquina;engine=motor;battery=batería;core=núcleo;lens=lente;glass=cristal;bottle=botella;vial=vial;flask=frasco;jar=tarro;cup=taza;bowl=cuenco;pot=olla;pan=sartén;kettle=tetera;spoon=cuchara;fork=tenedor;barrel=barril;crate=cajón;basket=cesta;sack=saco;backpack=mochila;candle=vela;lamp=lámpara;bell=campana;clock=reloj;mirror=espejo;comb=peine;umbrella=paraguas;flag=bandera;doll=muñeca;toy=juguete;ball=bola;royal jelly=jalea real;vampire=vampiro;witch=bruja;spirit=espíritu;smoke=humo;sweat=sudor;hardwood=madera dura;healing=curación;protection=protección;darkness=oscuridad;luck=suerte;death=muerte;courage=valor;wisdom=sabiduría;dream=sueño;drum=tambor;flute=flauta;harp=arpa;guitar=guitarra;painting=cuadro;vase=jarrón;chair=silla;table=mesa;bed=cama;door=puerta;window=ventana;ladder=escalera;tent=tienda;sail=vela;anchor=ancla;oar=remo;saddle=silla de montar;net=red;bait=cebo;trap=trampa;hoe=azada;saw=sierra;chisel=cincel;tongs=tenazas;anvil=yunque;fertilizer=fertilizante;soap=jabón;perfume=perfume;ink=tinta;paint=pintura;paper=papel;photo=foto;diary=diario;page=página;document=documento;blueprint=plano;recipe=receta;manual=manual;tome=tomo;rune=runa;seal=sello;emblem=emblema;badge=insignia;crest=blasón;totem=tótem;idol=ídolo;relic=reliquia;artifact=artefacto;trophy=trofeo;orb=orbe;sphere=esfera;cube=cubo;prism=prisma;star=estrella;flame=llama;snow=nieve;dew=rocío;cloud=nube;shadow=sombra;chunk=trozo;piece=trozo;lump=trozo;bundle=fardo;bone meal=harina de hueso;ointment=ungüento;salve=ungüento;pill=píldora;tonic=tónico;remedy=remedio;syrup=jarabe;incense=incienso
        katar=katar;trident=tridente;claymore=mandoble;broadsword=espada ancha;cutlass=alfanje;scimitar=cimitarra;club=garrote;flail=mangual;javelin=jabalina;sling=honda;slingshot=resortera;boomerang=bumerán;quiver=carcaj;scabbard=vaina;sheath=vaina;hilt=empuñadura;musket=mosquete;grimoire=grimorio;scepter=cetro;sceptre=cetro;breastplate=coraza;chestplate=peto;cuirass=coraza;gorget=gorjal;bracers=brazales;bracer=brazal;pauldrons=hombreras;leggings=calzas;vest=chaleco;sash=faja;scarf=bufanda;socks=calcetines;sock=calcetín;dress=vestido;skirt=falda;tiara=tiara;circlet=diadema;brooch=broche;pendant=colgante;goggles=gafas;glasses=gafas;garment=prenda;clothes=ropa
        volume=volumen;mode=modo;log=registro;level=nivel;speed=velocidad;settings=ajustes;options=opciones;list=lista;menu=menú;size=tamaño;brightness=brillo;damage=daño;resistance=resistencia;defense=defensa;chance=probabilidad;bonus=bonificación;slot=ranura;type=tipo;effect=efecto;effects=efectos;points=puntos;rate=índice;duration=duración;tree=árbol;shop=tienda;quest=misión
        剣=espada;つるぎ=espada;刀=katana;大剣=espadón;短剣=daga;ナイフ=cuchillo;斧=hacha;オノ=hacha;槍=lanza;弓=arco;矢=flecha;杖=bastón;つえ=bastón;ハンマー=martillo;銃=pistola;盾=escudo;たて=escudo;鎧=armadura;よろい=armadura;兜=yelmo;かぶと=yelmo;帽子=sombrero;ぼうし=sombrero;服=ropa;ふく=ropa;ローブ=túnica
        手袋=guantes;靴=zapatos;くつ=zapatos;ブーツ=botas;指輪=anillo;ゆびわ=anillo;腕輪=brazalete;うでわ=brazalete;首飾り=collar;お守り=amuleto;薬=medicina;くすり=medicina;薬草=hierba curativa;やくそう=hierba curativa;ポーション=poción;鍵=llave;カギ=llave;かぎ=llave;釣り竿=caña de pescar;釣竿=caña de pescar
        果実=fruta;実=fruto;ぶどう=uva;ブドウ=uva;りんご=manzana;リンゴ=manzana;ベリー=baya;花=flor;草=hierba;葉=hoja;枝=rama;根=raíz;種=semilla;きのこ=champiñón;キノコ=champiñón;木材=madera;丸太=tronco;砂=arena;土=tierra;粘土=arcilla;砂岩=arenisca;岩=roca;水晶=cristal;結晶=cristal;クリスタル=cristal;かけら=fragmento;欠片=fragmento;破片=fragmento;粉=polvo;灰=ceniza;石炭=carbón;真珠=perla;貝殻=concha;貝=concha;甲羅=caparazón;甲殻=caparazón;鱗=escama;ウロコ=escama;うろこ=escama;牙=colmillo;キバ=colmillo;爪=garra;ツメ=garra;角=cuerno;ツノ=cuerno;骨=hueso;羽=pluma;羽根=pluma;翼=ala;毛皮=piel;皮=piel;革=cuero;肉=carne;魚=pescado;卵=huevo;たまご=huevo;水=agua;塩=sal;はちみつ=miel;ハチミツ=miel;パン=pan;布=tela;糸=hilo;絹=seda;羊毛=lana;縄=cuerda;ロープ=cuerda;本=libro;手紙=carta;巻物=pergamino;箱=caja;瓶=botella;ランタン=farol;たいまつ=antorcha;鏡=espejo;鈴=campana;人形=muñeca;涙=lágrima;血=sangre;心臓=corazón;目玉=ojo;蟻=hormiga;アリ=hormiga;蛾=polilla;蝶=mariposa;石像=estatua;像=estatua;印=sello;紋章=emblema;インゴット=lingote;釘=clavo;歯車=engranaje;機械=máquina
        blessing=bendición;curse=maldición;blaster=bláster;bayonet=bayoneta;machete=machete;kunai=kunái;shuriken=shuriken;nunchaku=nunchaku;glaive=guja;polearm=arma de asta;pike=pica;greataxe=gran hacha;hatchet=hacha de mano;handaxe=hacha de mano;sledgehammer=mazo;morningstar=lucero del alba;cudgel=porra;quarterstaff=vara de combate;dart=dardo
        bangle=pulsera;headband=cinta para la cabeza;bandana=pañuelo;hairpin=horquilla;gambeson=gambesón;trousers=pantalones;slippers=zapatillas;locket=relicario;choker=gargantilla;anklet=tobillera
        sulfur=azufre;saltpeter=salitre;mercury=mercurio;aquamarine=aguamarina;extract=extracto;balm=bálsamo;draught=poción;brew=brebaje;philter=filtro;phial=frasco;crucible=crisol;cauldron=caldero;mortar=mortero;alembic=alambique;solvent=disolvente;reagent=reactivo;ingredient=ingrediente;catalyst=catalizador;neutralizer=neutralizador;supplement=suplemento
        pliers=alicates;wrench=llave inglesa;screwdriver=destornillador;furnace=horno;workbench=mesa de trabajo;lure=señuelo;compass=brújula;telescope=telescopio;spyglass=catalejo;campfire=fogata;blanket=manta;ration=ración;jerky=cecina;ale=cerveza;panacea=panacea
        音量=volumen;モード=modo;ログ=registro;記録=registro;画面=pantalla;レベル=nivel;鉱石=mineral;宝石=gema;石=piedra
    """)

    /**
     * A quién pertenece un objeto: «Hunter's Bow». Solo oficios, seres y cargos corrientes, y solo en una etiqueta que se entiende entera; un nombre
     * de persona no está aquí y lo resuelve el motor, y uno del glosario o deducido de la pantalla manda sobre esta lista.
     */
    private val OWNERS: Map<String, String> = table("""
        reaper=de la Parca;hunter=del cazador;alchemist=del alquimista;fairy=del hada;warrior=del guerrero;knight=del caballero;dragon=de dragón;witch=de bruja;mage=de mago;king=del rey
        queen=de la reina;prince=del príncipe;princess=de la princesa;emperor=del emperador;empress=de la emperatriz;lord=del señor;noble=de noble;hero=del héroe;heroine=de la heroína;thief=del ladrón;assassin=del asesino;rogue=del pícaro;ranger=del guardabosques
        archer=del arquero;soldier=del soldado;guard=del guardia;captain=del capitán;general=del general;commander=del comandante;gladiator=del gladiador;barbarian=del bárbaro;berserker=del berserker;samurai=del samurái;ninja=del ninja;paladin=del paladín;monk=del monje;priest=del sacerdote;priestess=de la sacerdotisa;cleric=del clérigo;druid=del druida;bard=del bardo
        wizard=del mago;sorcerer=del hechicero;sorceress=de la hechicera;warlock=del brujo;necromancer=del nigromante;summoner=del invocador;healer=del sanador;scholar=del erudito;sage=del sabio;pirate=del pirata;sailor=del marinero;merchant=del mercader;traveler=del viajero;traveller=del viajero;adventurer=del aventurero;explorer=del explorador;wanderer=del errante
        blacksmith=del herrero;farmer=del granjero;fisherman=del pescador;miner=del minero;chef=del chef;cook=del cocinero;carpenter=del carpintero;craftsman=del artesano;gatherer=del recolector;beginner=de principiante;novice=de principiante;apprentice=del aprendiz;champion=del campeón;executioner=del verdugo
        giant=de gigante;dwarf=de enano;elf=de elfo;goblin=de goblin;orc=de orco;demon=del demonio;devil=del diablo;angel=del ángel;goddess=de la diosa;vampire=de vampiro;ghost=de fantasma;phoenix=de fénix;unicorn=de unicornio;griffin=de grifo;serpent=de serpiente;snake=de serpiente;wolf=de lobo;lion=de león;bear=de oso;tiger=de tigre;eagle=de águila;spider=de araña;beast=de bestia
    """)

    /** «hunter's», «hunters'» o, si el lector perdió el apóstrofo, «hunters». */
    private fun owner(word: String): String? =
        if (word.endsWith('s') || word.endsWith('\'')) OWNERS[word.trimEnd('\'').removeSuffix("s").trimEnd('\'')] else null

    /** Lo que acompaña al nombre: concuerda con él, salvo lo que empieza por «de». */
    private val MODIFIERS: Map<String, String> = table("""
        ashen=ceniciento;iron=de hierro;steel=de acero;wooden=de madera;wood=de madera;leather=de cuero;stone=de piedra;bronze=de bronce;copper=de cobre;silver=de plata;gold=de oro;golden=dorado;bone=de hueso;glass=de cristal;crystal=de cristal;cloth=de tela;silk=de seda;wool=de lana;fur=de piel;obsidian=de obsidiana;mythril=de mithril;mithril=de mithril;diamond=de diamante;dragon=de dragón;chain=de malla
        handmade=hecho a mano;handcrafted=hecho a mano;weathered=desgastado;worn=desgastado;rusty=oxidado;rusted=oxidado;broken=roto;old=viejo;ancient=antiguo;new=nuevo;cursed=maldito;blessed=bendito;holy=sagrado;sacred=sagrado;dark=oscuro;enchanted=encantado;magic=mágico;magical=mágico;legendary=legendario;rare=raro;common=común;epic=épico;simple=sencillo;basic=básico;fine=refinado;reinforced=reforzado
        sharp=afilado;heavy=pesado;light=ligero;small=pequeño;large=grande;big=grande;empty=vacío;poisoned=envenenado;poison=de veneno;healing=curativo;flaming=llameante;frozen=congelado;burning=ardiente;ornate=ornamentado;cracked=agrietado;tattered=raído;torn=rasgado;training=de entrenamiento;practice=de práctica;hunting=de caza;fishing=de pesca;gathering=de recolección;mining=de minería;throwing=arrojadizo;ceremonial=ceremonial;royal=real;ritual=ritual
        fire=de fuego;ice=de hielo;frost=de escarcha;water=de agua;wind=de viento;earth=de tierra;lightning=de rayo;thunder=de trueno;shadow=de sombra;blood=de sangre;moon=de la luna;sun=del sol.;health=de salud;mana=de maná;stamina=de resistencia;strength=de fuerza;speed=de velocidad;power=de poder;war=de guerra;battle=de batalla;combat=de combate
        fresh=fresco;rotten=podrido;ripe=maduro;raw=crudo;cooked=cocinado;grilled=a la parrilla.;roasted=asado;boiled=cocido;fried=frito;baked=horneado;smoked=ahumado;dried=seco;dry=seco;burnt=quemado;burned=quemado;spicy=picante;sweet=dulce;sour=ácido;bitter=amargo;salted=salado;hot=caliente;cold=frío;warm=cálido;wet=mojado;delicious=delicioso
        pretty=bonito;beautiful=hermoso;ugly=feo;strange=extraño;mysterious=misterioso;nameless=sin nombre.;unknown=desconocido;ordinary=corriente;odd=raro;lost=perdido;hidden=oculto;forgotten=olvidado;ruined=en ruinas.;damaged=dañado;eroded=erosionado;corroded=corroído;crushed=machacado;chipped=mellado;shattered=hecho añicos;polished=pulido;refined=refinado;pure=puro;clear=transparente;cloudy=turbio;shiny=brillante;shining=brillante;glowing=resplandeciente;glittering=reluciente;sparkling=centelleante;radiant=radiante;dull=apagado;soft=blando;hard=duro;thick=grueso;thin=fino;long=largo;short=corto;tiny=diminuto;huge=enorme;giant=gigante;massive=enorme;round=redondo;flat=plano;hollow=hueco;sturdy=resistente;fragile=frágil;flexible=flexible;smooth=liso;rough=áspero;sticky=pegajoso;slimy=viscoso;fluffy=esponjoso;wild=silvestre;tasty=sabroso
        red=rojo;blue=azul;green=verde;yellow=amarillo;black=negro;white=blanco;gray=gris;grey=gris;purple=morado;pink=rosa.;brown=marrón;crimson=carmesí;scarlet=escarlata;azure=celeste;rainbow=arcoíris.;colorful=colorido;striped=a rayas.;toxic=tóxico;venomous=venenoso;demonic=demoníaco;divine=divino;spectral=espectral;celestial=celestial;lunar=lunar;solar=solar;arcane=arcano;haunted=embrujado;evil=malvado;heroic=heroico;noble=noble;precious=precioso;valuable=valioso;cheap=barato;expensive=caro;improved=mejorado;advanced=avanzado;superior=superior;greater=mayor;lesser=menor;special=especial;secret=secreto;mechanical=mecánico;electric=eléctrico;homemade=casero
        animal=de animal;bat=de murciélago;poisonous=venenoso;volcanic=volcánico;blacksmith=de herrero;herbal=de hierbas;sleeping=somnífero;lucky=de la suerte;sweat=de sudor;night=nocturno;morning=de la mañana;sea=de mar;ocean=del océano.;river=de río;forest=de bosque;mountain=de montaña;desert=de desierto;swamp=de pantano;cave=de cueva;spring=de manantial;winter=de invierno;summer=de verano;life=de vida;energy=de energía;restraint=de sujeción;cooking=de cocina;repair=de reparación;sewing=de coser;travel=de viaje;pirate=de pirata;platinum=de platino;tin=de estaño;brass=de latón;lead=de plomo;orichalcum=de oricalco;adamantite=de adamantita;adamantium=de adamantio;titanium=de titanio;ivory=de marfil;ebony=de ébano;oak=de roble;pine=de pino;birch=de abedul;maple=de arce;cedar=de cedro;willow=de sauce;straw=de paja;velvet=de terciopelo;porcelain=de porcelana;clay=de arcilla;paper=de papel;core=de núcleo
        voice=de voz;music=de música;sound=de sonido;effects=de efectos;event=de eventos;item=de objetos;weapon=de arma;armor=de armadura;equipment=de equipamiento;skill=de habilidad;skills=de habilidades;quest=de misiones;enemy=de enemigo;character=de personaje;party=de grupo;camera=de cámara;screen=de pantalla;text=de texto;window=de ventana;button=de botones;control=de control;game=de juego;inventory=de inventario;crafting=de fabricación;recipe=de recetas;difficulty=de dificultad;display=de pantalla;save=de guardado;message=de mensajes;attack=de ataque;defense=de defensa;critical=crítico;experience=de experiencia;elemental=elemental;physical=físico;movement=de movimiento;vibration=de vibración
        master=general;photo=foto.;story=historia.;auto=automático;screenshot=de captura
        鉄の=de hierro;鉄=de hierro;てつ=de hierro;鋼=de acero;はがね=de acero;鋼鉄=de acero;木=de madera;木製=de madera;革=de cuero;皮=de cuero;かわ=de cuero;銀=de plata;ぎん=de plata;金=de oro;黄金=de oro;青銅=de bronce;銅=de cobre;どう=de cobre;石=de piedra;骨=de hueso;水晶=de cristal;竜=de dragón;ドラゴン=de dragón
        古い=viejo;古びた=desgastado;錆びた=oxidado;さびた=oxidado;壊れた=roto;手作り=hecho a mano;呪われた=maldito;聖なる=sagrado;伝説=legendario;魔法=mágico;炎=de fuego;火=de fuego;氷=de hielo;雷=de rayo;風=de viento;水=de agua;光=de luz;闇=de oscuridad;毒=de veneno;勇者=del héroe.;騎士=de caballero;王=del rey.
        新鮮な=fresco;名もなき=sin nombre.;名もない=sin nombre.;きれいな=bonito;美しい=hermoso;不思議な=misterioso;謎の=misterioso;普通の=corriente;大型=grande;巨大な=gigante;風化した=erosionado;凍った=congelado;乾いた=seco;腐った=podrido;赤い=rojo;青い=azul;緑=verde;黒い=negro;白い=blanco;黄色い=amarillo;虹色=arcoíris.;虹=arcoíris.;柔らかい=blando;硬い=duro;太い=grueso;細い=fino;重い=pesado;鋭い=afilado;新しい=nuevo;動物=de animal;獣=de bestia;ケモノ=de bestia;鳥=de pájaro;海=de mar;森=de bosque;月=de la luna;太陽=del sol.;妖精=de hada;狼=de lobo;オオカミ=de lobo;熊=de oso;クモ=de araña;亀=de tortuga;カメ=de tortuga
        ボイス=de voz;音声=de voz;音楽=de música;効果音=de efectos;写真=foto.;イベント=de eventos;採集=de recolección;回復=curativo;力=de fuerza;小さな=pequeño;大きな=grande
    """)

    /** Etiquetas hechas, y tras la barra una forma breve si se entiende sola. */
    private val TERMS: Map<String, String> = table("""
        accept=Aceptar;cancel=Cancelar;confirm=Confirmar;return=Volver;close=Cerrar;exit=Salir;quit=Salir
        yes=Sí;no=No;ok=Aceptar;on=Activado|Sí;off=Desactivado|No;go=Ir;next=Siguiente;previous=Anterior;select=Seleccionar;details=Detalles;help=Ayuda;sort=Ordenar
        start=Empezar;continue=Continuar;resume=Reanudar;retry=Reintentar;pause=Pausa;new game=Nueva partida;load game=Cargar partida
        save game=Guardar partida;save data=Datos guardados;load=Cargar;delete=Borrar;overwrite=Sobrescribir
        quick save=Guardado rápido;quick load=Carga rápida;auto save=Autoguardado;autosave=Autoguardado;main menu=Menú principal
        return to title=Volver al título;title screen=Pantalla de título;options=Opciones;settings=Ajustes;system=Sistema;controls=Controles
        audio=Sonido;sound=Sonido;graphics=Gráficos;display=Pantalla;language=Idioma;subtitles=Subtítulos;difficulty=Dificultad
        easy=Fácil;normal=Normal;hard=Difícil;tutorial=Tutorial;hint=Pista;hints=Pistas;notes=Notas;info=Información
        description=Descripción;effect=Efecto;effects=Efectos;warning=Atención;none=Ninguno;empty=Vacío;all=Todo;other=Otros;total=Total
        item=Objeto;items=Objetos;key items=Objetos clave;inventory=Inventario;bag=Bolsa;container=Contenedor;storage=Almacén;gold=Oro
        equip=Equipar;equipped=Equipado;unequip=Quitar;equipment=Equipamiento;gear=Equipo;weapon=Arma;weapons=Armas;armor=Armadura
        armour=Armadura;shield=Escudo;helmet=Casco;accessory=Accesorio;accessories=Accesorios;material=Material;materials=Materiales
        use=Usar;discard=Desechar;drop=Soltar;buy=Comprar;sell=Vender;shop=Tienda;craft=Fabricar;crafting=Fabricación;recipe=Receta
        recipes=Recetas;recipe book=Libro de recetas|Recetas;gathering=Recolección;gathering tools=Herramientas de recolección|Herramientas;tools=Herramientas
        quest=Misión;quests=Misiones;main quest=Misión principal;side quest=Misión secundaria;side quests=Misiones secundarias
        mission=Misión;missions=Misiones;objective=Objetivo;objectives=Objetivos;journal=Diario;map=Mapa;world map=Mapa del mundo|Mapa
        status=Estado;stats=Estadísticas;skills=Habilidades;ability=Habilidad;abilities=Habilidades;magic=Magia
        spell=Hechizo;spells=Hechizos;formation=Formación;characters=Personajes;enemy=Enemigo;enemies=Enemigos;ally=Aliado
        allies=Aliados;boss=Jefe;leader=Líder;player=Jugador;attack=Ataque;defense=Defensa;defence=Defensa;speed=Velocidad;strength=Fuerza
        agility=Agilidad;intelligence=Inteligencia;vitality=Vitalidad;luck=Suerte;resistance=Resistencia;accuracy=Precisión;evasion=Evasión
        attacker=Atacante;defender=Defensor;supporter=Apoyo;escape=Huir;flee=Huir;battle=Combate;auto battle=Combate automático
        turn=Turno;critical=Crítico;critical hit=Golpe crítico;miss=Fallo;victory=Victoria;defeat=Derrota;game over=Fin de la partida
        level up=Subida de nivel;experience=Experiencia;health=Salud;stamina=Resistencia;mana=Maná;damage=Daño;talk=Hablar
        examine=Examinar;search=Buscar;open=Abrir;gallery=Galería;achievements=Logros;credits=Créditos;chapter=Capítulo;prologue=Prólogo
        epilogue=Epílogo;loading=Cargando;loading...=Cargando...;now loading=Cargando;now loading...=Cargando...;saving...=Guardando...
        はじめから=Nueva partida;つづきから=Continuar;ニューゲーム=Nueva partida;コンティニュー=Continuar;セーブ=Guardar;ロード=Cargar
        設定=Ajustes;オプション=Opciones;システム=Sistema;終了=Salir;戻る=Volver;もどる=Volver;決定=Aceptar;キャンセル=Cancelar
        はい=Sí;いいえ=No;閉じる=Cerrar;次へ=Siguiente;前へ=Anterior;ヘルプ=Ayuda;ヒント=Pista;ギャラリー=Galería
        アイテム=Objetos;どうぐ=Objetos;道具=Objetos;持ち物=Inventario;装備=Equipo;そうび=Equipo;武器=Arma;ぶき=Arma;防具=Armadura;ぼうぐ=Armadura
        アクセサリー=Accesorio;素材=Materiales;スキル=Habilidades;特技=Habilidades;とくぎ=Habilidades;まほう=Magia;魔法=Magia;じゅもん=Hechizos
        ステータス=Estado;つよさ=Estado;強さ=Estado;仲間=Compañeros;なかま=Compañeros;地図=Mapa;マップ=Mapa;クエスト=Misión;ミッション=Misión
        攻撃=Atacar;こうげき=Atacar;防御=Defender;ぼうぎょ=Defender;にげる=Huir;逃げる=Huir;たたかう=Luchar;さくせん=Tácticas
        攻撃力=Ataque;こうげき力=Ataque;防御力=Defensa;しゅび力=Defensa;すばやさ=Velocidad;素早さ=Velocidad;ちから=Fuerza;体力=Salud
        経験値=Experiencia;お金=Dinero;買う=Comprar;かう=Comprar;売る=Vender;うる=Vender;使う=Usar;つかう=Usar;すてる=Desechar;捨てる=Desechar
        話す=Hablar;はなす=Hablar;しらべる=Examinar;調べる=Examinar;勝利=Victoria;敗北=Derrota;ゲームオーバー=Fin de la partida
        event log=Registro de eventos|Registro;photo mode=Modo foto|Foto;story mode=Modo historia|Historia;memo=Nota;memos=Notas;run=Correr;jump=Saltar;dodge=Esquivar;crouch=Agacharse;reload=Recargar;interact=Interactuar;reset=Restablecer;apply=Aplicar;default=Predeterminado
        menu=Menú;sort items=Ordenar objetos|Ordenar;equipped weapon=Arma equipada;skill points=Puntos de habilidad;skill point=Punto de habilidad;skill tree=Árbol de habilidades;fast travel=Viaje rápido;quick access=Acceso rápido;voice volume=Volumen de voz|Voz;music volume=Volumen de música|Música;master volume=Volumen general|General;sound effects=Efectos de sonido
        level=Nivel;max level=Nivel máximo;power up=Mejora;upgrade=Mejorar;durability=Durabilidad;weight=Peso;value=Valor;price=Precio;quantity=Cantidad;consumable=Consumible;consumables=Consumibles;treasure=Tesoro;rarity=Rareza;common=Común;rare=Raro;epic=Épico;legendary=Legendario;unique=Único
        critical rate=Probabilidad de crítico;critical damage=Daño crítico;critical chance=Probabilidad de crítico;attack power=Poder de ataque;attack speed=Velocidad de ataque;magic attack=Ataque mágico;magic defense=Defensa mágica;physical attack=Ataque físico;physical defense=Defensa física;magic power=Poder mágico;dexterity=Destreza;wisdom=Sabiduría;charisma=Carisma;endurance=Aguante
        poison=Veneno;poisoned=Envenenado;stun=Aturdimiento;stunned=Aturdido;sleep=Sueño;paralysis=Parálisis;burn=Quemadura;bleed=Sangrado;silence=Silencio;blind=Ceguera;buff=Mejora;debuff=Penalización;cooldown=Enfriamiento;combo=Combo;parry=Desviar;heal=Curar;revive=Revivir;summon=Invocar
        chain mail=Cota de malla;plate armor=Armadura de placas;light armor=Armadura ligera;heavy armor=Armadura pesada;health potion=Poción de salud;mana potion=Poción de maná;first aid kit=Botiquín;map fragment=Fragmento de mapa
        ui scale=Escala de la interfaz|Escala;text scale=Escala del texto|Escala;render scale=Escala de resolución|Escala;resolution scale=Escala de resolución|Escala;hide ui=Ocultar interfaz|Ocultar;hide hud=Ocultar interfaz|Ocultar;hide helmet=Ocultar casco;stone of fire=Piedra de fuego;crew=Equipo;photo=Foto;current level=Nivel actual;next level=Siguiente nivel;current weapon=Arma actual;current quest=Misión actual;switch weapon=Cambiar de arma;switch weapons=Cambiar de arma;switch character=Cambiar de personaje;change weapon=Cambiar de arma;open map=Abrir mapa;save point=Punto de guardado;party members=Miembros del grupo
        メニュー=Menú;写真モード=Modo foto|Foto;フォトモード=Modo foto|Foto;イベントログ=Registro de eventos|Registro;採集道具=Herramientas de recolección|Herramientas;メモ=Nota;並べ替え=Ordenar;詳細=Detalles;選択=Seleccionar;会心の一撃=Golpe crítico;クリティカル=Crítico;ダメージ=Daño;レベルアップ=Subida de nivel;走る=Correr;ジャンプ=Saltar;調合=Alquimia;合成=Fabricación;記録=Registro
        burned=Quemado;bleeding=Sangrado;frozen=Congelado;frostbite=Congelación;shocked=Electrocutado;petrified=Petrificado;petrification=Petrificación;confused=Confundido;confusion=Confusión;charmed=Hechizado;cursed=Maldito;silenced=Silenciado;slowed=Ralentizado;blinded=Cegado;weakened=Debilitado;fatigue=Fatiga;hunger=Hambre;thirst=Sed;exhausted=Agotado;knockdown=Derribo;knocked out=Inconsciente
        regeneration=Regeneración;invincible=Invencible;immune=Inmune;immunity=Inmunidad;instant death=Muerte instantánea;status effect=Estado alterado;status effects=Estados alterados;status ailments=Estados alterados
        active skill=Habilidad activa;active skills=Habilidades activas;passive skill=Habilidad pasiva;passive skills=Habilidades pasivas;special skill=Habilidad especial;special attack=Ataque especial;combo attack=Ataque en cadena;counterattack=Contraataque;double jump=Doble salto;sprint=Correr;resurrect=Resucitar
        charge attack=Ataque cargado;heavy attack=Ataque fuerte;light attack=Ataque ligero;normal attack=Ataque normal;normal attacks=Ataques normales;ranged attack=Ataque a distancia;melee attack=Ataque cuerpo a cuerpo;base attack=Ataque base;magical attack=Ataque mágico;area damage=Daño en área;true damage=Daño verdadero;area of effect=Área de efecto;attack range=Alcance de ataque;armor penetration=Penetración de armadura
        hit points=Puntos de vida;max hp=PS máximos;max mp=PM máximos;max health=Salud máxima;max stamina=Resistencia máxima;critical hit rate=Probabilidad de crítico;crit rate=Probabilidad de crítico;crit chance=Probabilidad de crítico;crit damage=Daño crítico;mp cost=Coste de PM;cooldown time=Tiempo de enfriamiento;to next level=Para el siguiente nivel
        level required=Nivel necesario;required level=Nivel necesario;requirements=Requisitos;required materials=Materiales necesarios;reward=Recompensa;rewards=Recompensas;quest complete=Misión completada;quest completed=Misión completada;quest failed=Misión fallida;quest accepted=Misión aceptada;active quests=Misiones activas;completed quests=Misiones completadas;available quests=Misiones disponibles;mission complete=Misión completada;mission failed=Misión fallida;objective complete=Objetivo completado;current objective=Objetivo actual;main story=Historia principal
        completed=Completado;in progress=En curso;available=Disponible;unavailable=No disponible;locked=Bloqueado;unlocked=Desbloqueado;optional=Opcional;character=Personaje;bestiary=Bestiario;encyclopedia=Enciclopedia;compendium=Compendio;collection=Colección;collectibles=Coleccionables;trophies=Trofeos;ranking=Clasificación;leaderboard=Clasificación;statistics=Estadísticas
        uncommon=Poco común;exotic=Exótico;mythic=Mítico;enhance=Mejorar;enchant=Encantar;enchantment=Encantamiento;enchantments=Encantamientos;repair=Reparar;dismantle=Desmontar;synthesize=Sintetizar;synthesis=Síntesis;alchemy=Alquimia;smithing=Herrería;cooking=Cocina;fishing=Pesca;mining=Minería;woodcutting=Tala;farming=Agricultura;hunting=Caza;ingredients=Ingredientes
        main weapon=Arma principal;secondary weapon=Arma secundaria;sub weapon=Arma secundaria;two-handed=A dos manos;one-handed=A una mano;two-handed sword=Espada a dos manos;one-handed sword=Espada a una mano;head armor=Armadura de cabeza;body armor=Armadura de cuerpo;leg armor=Armadura de piernas;ranged weapon=Arma a distancia;ranged weapons=Armas a distancia;melee weapon=Arma cuerpo a cuerpo;melee weapons=Armas cuerpo a cuerpo
        consumable items=Objetos consumibles;valuables=Objetos de valor;miscellaneous=Varios;misc=Varios;compare=Comparar;transfer=Transferir;take all=Tomar todo;favorites=Favoritos;sell all=Vender todo;buy back=Recomprar;purchase=Comprar;total price=Precio total;money=Dinero;currency=Moneda;in stock=Disponible;sold out=Agotado;out of stock=Agotado;fireball=Bola de fuego
        dash=Correr;walk=Caminar;swim=Nadar;climb=Trepar;glide=Planear;slide=Deslizarse;sneak=Sigilo;stealth=Sigilo;kick=Patada;throw=Lanzar;grab=Agarrar;push=Empujar;pull=Tirar;pick up=Recoger;move=Moverse;shoot=Disparar;zoom=Zoom;zoom in=Acercar;zoom out=Alejar;rotate=Girar;lock on=Fijar objetivo|Fijar;change target=Cambiar objetivo;switch target=Cambiar objetivo;take cover=Cubrirse;dismount=Desmontar;dash attack=Ataque en carrera;jump attack=Ataque en salto;quick attack=Ataque rápido;weak attack=Ataque débil;strong attack=Ataque fuerte;finisher=Remate;air dash=Impulso aéreo;wall jump=Salto en pared;auto run=Carrera automática;always run=Correr siempre;toggle run=Alternar carrera;quick step=Paso rápido;perfect guard=Defensa perfecta;perfect dodge=Esquiva perfecta;quick item=Objeto rápido;quick items=Objetos rápidos;use item=Usar objeto;quick slot=Acceso rápido;quick slots=Accesos rápidos
        controller=Mando;gamepad=Mando;keyboard=Teclado;mouse=Ratón;left stick=Palanca izquierda;right stick=Palanca derecha;d-pad=Cruceta;button layout=Distribución de botones;control settings=Ajustes de control;key bindings=Asignación de teclas;key config=Asignación de teclas;key configuration=Asignación de teclas;button config=Asignación de botones;sensitivity=Sensibilidad;camera sensitivity=Sensibilidad de la cámara;invert camera=Invertir cámara;reset camera=Centrar cámara;camera reset=Centrar cámara;vibration=Vibración;rumble=Vibración
        equip weapon=Equipar arma;unequip all=Quitar todo;auto equip=Equipar automático;remove=Quitar;recommended=Recomendado;optimize=Optimizar;drop item=Soltar objeto;item box=Caja de objetos;carry weight=Peso máximo;weight limit=Límite de peso;ammo=Munición;ammunition=Munición;headgear=Casco;footwear=Calzado;outfit=Atuendo;outfits=Atuendos;costume=Traje;costumes=Trajes
        毒=Veneno;どく=Veneno;麻痺=Parálisis;眠り=Sueño;混乱=Confusión;消耗品=Consumibles;回復薬=Poción curativa;宝箱=Cofre;音量=Volumen;ボイス音量=Volumen de voz|Voz
    """)
}
