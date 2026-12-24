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
        val out = TERMS[name]?.substringBefore('|') ?: SENSES[name]?.let(::sense) ?: compose(name) ?: return null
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
        val words = if (name.any { it.code >= 0x3040 }) japanese(name) else name.split(' ')
        if (words == null || words.size > 5) return null
        // El nombre puede tener dos palabras: «fishing rod».
        val size = (minOf(2, words.size) downTo 1).firstOrNull { noun(words.takeLast(it).joinToString(" ")) != null } ?: return null
        val (noun, plural) = noun(words.takeLast(size).joinToString(" "))!!
        val first = noun.substringBefore(' ')
        val feminine = first in FEMININE || first !in MASCULINE && Regex("(a|ión|dad)$").containsMatchIn(first.removeSuffix("s"))
        val many = plural || first.endsWith("s") && first !in setOf("arnés")
        val rest = words.dropLast(size).asReversed().map { MODIFIERS[it] ?: return null }
        val out = (listOf(if (plural) plural(noun) else noun) + rest.map { agree(it, feminine, many) }).joinToString(" ")
        return out.replaceFirstChar { it.uppercase() }
    }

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
        word.endsWith("ón") -> word.dropLast(2) + "ones"
        word.endsWith("án") -> word.dropLast(2) + "anes"
        word.endsWith("z") -> word.dropLast(1) + "ces"
        else -> word + "es"
    }

    private fun agree(modifier: String, feminine: Boolean, many: Boolean): String {
        // El punto marca lo que tampoco cambia: «Modo foto».
        if (modifier.startsWith("de ") || modifier.endsWith(".")) return modifier.removeSuffix(".")
        val first = modifier.substringBefore(' ')
        val gendered = if (feminine && first.endsWith("o")) first.dropLast(1) + "a" else if (feminine && first.endsWith("or")) first + "a" else first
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

    private fun key(s: String) = s.trim().trimEnd(':', '：').lowercase().replace(Regex("\\s+"), " ")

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
        order=COMMANDS:Orden;rank=STATS:Rango;type=COMMANDS:Tipo,ITEMS:Tipo;case=ITEMS:Estuche;draw=COMMANDS:Desenfundar;aim=COMMANDS:Apuntar;run on=COMMANDS:Correr
        cast=PEOPLE:Reparto,COMMANDS:Lanzar;spring=ITEMS:Muelle;bat=ITEMS:Bate;pickaxe=ITEMS:Pico;pick=ITEMS:Pico;bar=ITEMS:Barra;kit=ITEMS:Kit
    """).mapValues { (_, v) -> v.split(',').associate { s -> Topic.entries.firstOrNull { it.name == s.substringBefore(':') } to s.substringAfter(':') } }

    /** Etiquetas que dicen de qué trata la pantalla. */
    private val TOPICS: Map<String, Topic> = listOf(
        Topic.ITEMS to "weapon,weapons,armor,armour,armors,item,items,inventory,equipment,gear,bag,storage,shop,buy,sell,materials,consumables,accessories,key items,craft,crafting,equip,unequip," +
            "武器,防具,アイテム,どうぐ,道具,持ち物,装備,そうび,素材",
        Topic.COMMANDS to "confirm,cancel,accept,close,exit,menu,options,settings,continue,new game,load game,load,select,next,previous,help,details,sort,resume,quit,controls,audio,graphics,language," +
            "photo mode,jump,run,dodge,interact,event log,world map,map,決定,戻る,キャンセル,設定,セーブ,ロード",
        Topic.STATS to "attack,defense,defence,strength,agility,vitality,intelligence,luck,speed,dexterity,accuracy,evasion,stats,status,critical,攻撃力,防御力,すばやさ,素早さ,ちから",
        Topic.PEOPLE to "director,producer,programmer,programmers,designer,artist,artists,composer,credits,executive producer,special thanks,customers,visitors,employees,manager",
        Topic.BODY to "helmet,torso,gloves,boots,shoulders,waist,neck,wrists,finger,off hand,main hand,left hand,right hand,頭,腕,足",
    ).flatMap { (topic, words) -> words.split(',').map { it to topic } }.toMap()

    /** Los que no se delatan por la terminación. */
    private val FEMININE = setOf("llave", "piel", "carne", "flor", "leche", "red", "sal", "miel", "nave", "torre")
    private val MASCULINE = setOf("mapa")

    private val NOUNS: Map<String, String> = table("""
        sword=espada;longsword=espada larga;shortsword=espada corta;short sword=espada corta;long sword=espada larga;greatsword=espadón;great sword=espadón;blade=hoja;dagger=daga;knife=cuchillo
        axe=hacha;battle axe=hacha de batalla;battleaxe=hacha de batalla;hammer=martillo;warhammer=martillo de guerra;mace=maza;spear=lanza;lance=lanza;halberd=alabarda;scythe=guadaña;sickle=hoz
        staff=bastón;wand=varita;rod=vara;fishing rod=caña de pescar;bow=arco;longbow=arco largo;crossbow=ballesta;arrow=flecha;bolt=virote;whip=látigo;katana=katana;rapier=estoque;saber=sable;sabre=sable
        gun=pistola;pistol=pistola;rifle=rifle;shotgun=escopeta;revolver=revólver;cannon=cañón;grenade=granada;bomb=bomba;ammo=munición;bullet=bala;shield=escudo;buckler=broquel
        armor=armadura;armour=armadura;helmet=casco;helm=yelmo;hood=capucha;hat=sombrero;cap=gorra;crown=corona;mask=máscara;robe=túnica;cloak=capa;cape=capa;shirt=camisa;tunic=túnica;coat=abrigo;jacket=chaqueta
        gauntlets=guanteletes;gauntlet=guantelete;gloves=guantes;glove=guante;boots=botas;shoes=zapatos;sandals=sandalias;greaves=grebas;pants=pantalones;belt=cinturón;ring=anillo;amulet=amuleto;necklace=collar;earring=pendiente;bracelet=brazalete;talisman=talismán;charm=amuleto
        potion=poción;elixir=elixir;ether=éter;antidote=antídoto;medicine=medicina;herb=hierba;bandage=venda;food=comida;bread=pan;meat=carne;fish=pescado;apple=manzana;mushroom=champiñón;water=agua;milk=leche;honey=miel;egg=huevo;salt=sal
        ore=mineral;ingot=lingote;gem=gema;crystal=cristal;stone=piedra;wood=madera;leather=cuero;cloth=tela;bone=hueso;feather=pluma;fang=colmillo;claw=garra;scale=escama;hide=piel;pelt=piel;fur=piel;dust=polvo;shard=fragmento;fragment=fragmento;essence=esencia;soul=alma
        key=llave;map=mapa;book=libro;scroll=pergamino;letter=carta;note=nota;coin=moneda;torch=antorcha;lantern=farol;rope=cuerda;pickaxe=pico;shovel=pala;bucket=cubo;lockpick=ganzúa;chest=cofre;box=caja;bag=bolsa;pouch=bolsa;tools=herramientas;tool=herramienta;ticket=billete;medal=medalla;statue=estatua
        volume=volumen;mode=modo;log=registro;level=nivel;speed=velocidad;settings=ajustes;options=opciones;list=lista;menu=menú;size=tamaño;brightness=brillo;damage=daño;resistance=resistencia;defense=defensa;chance=probabilidad;bonus=bonificación;slot=ranura;type=tipo;effect=efecto;effects=efectos;points=puntos;rate=índice;duration=duración;tree=árbol;shop=tienda;quest=misión
        剣=espada;つるぎ=espada;刀=katana;大剣=espadón;短剣=daga;ナイフ=cuchillo;斧=hacha;オノ=hacha;槍=lanza;弓=arco;矢=flecha;杖=bastón;つえ=bastón;ハンマー=martillo;銃=pistola;盾=escudo;たて=escudo;鎧=armadura;よろい=armadura;兜=yelmo;かぶと=yelmo;帽子=sombrero;ぼうし=sombrero;服=ropa;ふく=ropa;ローブ=túnica
        手袋=guantes;靴=zapatos;くつ=zapatos;ブーツ=botas;指輪=anillo;ゆびわ=anillo;腕輪=brazalete;うでわ=brazalete;首飾り=collar;お守り=amuleto;薬=medicina;くすり=medicina;薬草=hierba curativa;やくそう=hierba curativa;ポーション=poción;鍵=llave;カギ=llave;かぎ=llave;釣り竿=caña de pescar;釣竿=caña de pescar
        音量=volumen;モード=modo;ログ=registro;記録=registro;画面=pantalla;レベル=nivel;鉱石=mineral;宝石=gema;石=piedra
    """)

    /** Lo que acompaña al nombre: concuerda con él, salvo lo que empieza por «de». */
    private val MODIFIERS: Map<String, String> = table("""
        iron=de hierro;steel=de acero;wooden=de madera;wood=de madera;leather=de cuero;stone=de piedra;bronze=de bronce;copper=de cobre;silver=de plata;gold=de oro;golden=dorado;bone=de hueso;glass=de cristal;crystal=de cristal;cloth=de tela;silk=de seda;wool=de lana;fur=de piel;obsidian=de obsidiana;mythril=de mithril;mithril=de mithril;diamond=de diamante;dragon=de dragón;chain=de malla
        handmade=hecho a mano;handcrafted=hecho a mano;weathered=desgastado;worn=desgastado;rusty=oxidado;rusted=oxidado;broken=roto;old=viejo;ancient=antiguo;new=nuevo;cursed=maldito;blessed=bendito;holy=sagrado;sacred=sagrado;dark=oscuro;enchanted=encantado;magic=mágico;magical=mágico;legendary=legendario;rare=raro;common=común;epic=épico;simple=sencillo;basic=básico;fine=refinado;reinforced=reforzado
        sharp=afilado;heavy=pesado;light=ligero;small=pequeño;large=grande;big=grande;empty=vacío;poisoned=envenenado;poison=de veneno;healing=curativo;flaming=llameante;frozen=congelado;burning=ardiente;ornate=ornamentado;cracked=agrietado;tattered=raído;torn=rasgado;training=de entrenamiento;practice=de práctica;hunting=de caza;fishing=de pesca;gathering=de recolección;mining=de minería;throwing=arrojadizo;ceremonial=ceremonial;royal=real;ritual=ritual
        fire=de fuego;ice=de hielo;frost=de escarcha;water=de agua;wind=de viento;earth=de tierra;lightning=de rayo;thunder=de trueno;shadow=de sombra;blood=de sangre;moon=de la luna;sun=del sol.;health=de salud;mana=de maná;stamina=de resistencia;strength=de fuerza;speed=de velocidad;power=de poder;war=de guerra;battle=de batalla;combat=de combate;hunter's=de cazador;knight's=de caballero;mage's=de mago;wizard's=de mago;king's=del rey.;soldier's=de soldado
        voice=de voz;music=de música;sound=de sonido;effects=de efectos;event=de eventos;item=de objetos;weapon=de arma;armor=de armadura;equipment=de equipamiento;skill=de habilidad;skills=de habilidades;quest=de misiones;enemy=de enemigo;character=de personaje;party=de grupo;camera=de cámara;screen=de pantalla;text=de texto;window=de ventana;button=de botones;control=de control;game=de juego;inventory=de inventario;crafting=de fabricación;recipe=de recetas;difficulty=de dificultad;display=de pantalla;save=de guardado;message=de mensajes;attack=de ataque;defense=de defensa;critical=crítico;experience=de experiencia;elemental=elemental;physical=físico;magical=mágico;movement=de movimiento;vibration=de vibración
        master=general;photo=foto.;story=historia.;auto=automático;screenshot=de captura;battle=de combate
        鉄の=de hierro;鉄=de hierro;てつ=de hierro;鋼=de acero;はがね=de acero;鋼鉄=de acero;木=de madera;木製=de madera;革=de cuero;皮=de cuero;かわ=de cuero;銀=de plata;ぎん=de plata;金=de oro;黄金=de oro;青銅=de bronce;銅=de cobre;どう=de cobre;石=de piedra;骨=de hueso;水晶=de cristal;竜=de dragón;ドラゴン=de dragón
        古い=viejo;古びた=desgastado;錆びた=oxidado;さびた=oxidado;壊れた=roto;手作り=hecho a mano;呪われた=maldito;聖なる=sagrado;伝説=legendario;魔法=mágico;炎=de fuego;火=de fuego;氷=de hielo;雷=de rayo;風=de viento;水=de agua;光=de luz;闇=de oscuridad;毒=de veneno;勇者=del héroe.;騎士=de caballero;王=del rey.
        ボイス=de voz;音声=de voz;音楽=de música;効果音=de efectos;写真=foto.;イベント=de eventos;採集=de recolección;回復=curativo;力=de fuerza;小さな=pequeño;大きな=grande
    """)

    /** Etiquetas hechas, y tras la barra una forma breve si se entiende sola. */
    private val TERMS: Map<String, String> = table("""
        accept=Aceptar;cancel=Cancelar;confirm=Confirmar;return=Volver;close=Cerrar;exit=Salir;quit=Salir
        yes=Sí;no=No;ok=Aceptar;next=Siguiente;previous=Anterior;select=Seleccionar;details=Detalles;help=Ayuda;sort=Ordenar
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
        photo=Foto;current level=Nivel actual;next level=Siguiente nivel;current weapon=Arma actual;current quest=Misión actual;switch weapon=Cambiar de arma;switch weapons=Cambiar de arma;switch character=Cambiar de personaje;change weapon=Cambiar de arma;open map=Abrir mapa;save point=Punto de guardado;party members=Miembros del grupo
        メニュー=Menú;写真モード=Modo foto|Foto;フォトモード=Modo foto|Foto;イベントログ=Registro de eventos|Registro;採集道具=Herramientas de recolección|Herramientas;メモ=Nota;並べ替え=Ordenar;詳細=Detalles;選択=Seleccionar;会心の一撃=Golpe crítico;クリティカル=Crítico;ダメージ=Daño;レベルアップ=Subida de nivel;走る=Correr;ジャンプ=Saltar;調合=Alquimia;合成=Fabricación;記録=Registro
        毒=Veneno;どく=Veneno;麻痺=Parálisis;眠り=Sueño;混乱=Confusión;素材=Materiales;消耗品=Consumibles;回復薬=Poción curativa;宝箱=Cofre;音量=Volumen;ボイス音量=Volumen de voz|Voz
    """)
}
