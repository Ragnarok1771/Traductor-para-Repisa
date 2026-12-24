package com.yumikata.app.filter

/**
 * Terminología común de menús y combate, válida en cualquier juego. Solo se usa cuando la
 * etiqueta entera es el término («Status», no «check your status»): ahí el motor no tiene
 * contexto y suele equivocarse. El glosario de la persona manda siempre sobre ella.
 */
object GameTerms {

    /** La traducción de [label], o nulo si no es un término conocido. */
    fun find(label: String): String? = TERMS[key(label)]

    private fun key(s: String) = s.trim().trimEnd(':', '：').lowercase().replace(Regex("\\s+"), " ")

    private val TERMS: Map<String, String> = """
        accept=Aceptar;cancel=Cancelar;confirm=Confirmar;back=Volver;return=Volver;close=Cerrar;exit=Salir;quit=Salir
        yes=Sí;no=No;ok=Aceptar;next=Siguiente;previous=Anterior;select=Seleccionar;details=Detalles;help=Ayuda;sort=Ordenar
        start=Empezar;continue=Continuar;resume=Reanudar;retry=Reintentar;pause=Pausa;new game=Nueva partida;load game=Cargar partida
        save=Guardar;save game=Guardar partida;save data=Datos guardados;load=Cargar;delete=Borrar;overwrite=Sobrescribir
        quick save=Guardado rápido;quick load=Carga rápida;auto save=Autoguardado;autosave=Autoguardado;main menu=Menú principal
        return to title=Volver al título;title screen=Pantalla de título;options=Opciones;settings=Ajustes;system=Sistema;controls=Controles
        audio=Sonido;sound=Sonido;graphics=Gráficos;display=Pantalla;language=Idioma;subtitles=Subtítulos;difficulty=Dificultad
        easy=Fácil;normal=Normal;hard=Difícil;tutorial=Tutorial;hint=Pista;hints=Pistas;notes=Notas;info=Información;log=Registro
        description=Descripción;effect=Efecto;effects=Efectos;warning=Atención;none=Ninguno;empty=Vacío;all=Todo;other=Otros;total=Total
        item=Objeto;items=Objetos;key items=Objetos clave;inventory=Inventario;bag=Bolsa;container=Contenedor;storage=Almacén;gold=Oro
        equip=Equipar;equipped=Equipado;unequip=Quitar;equipment=Equipamiento;gear=Equipo;weapon=Arma;weapons=Armas;armor=Armadura
        armour=Armadura;shield=Escudo;helmet=Casco;accessory=Accesorio;accessories=Accesorios;material=Material;materials=Materiales
        use=Usar;discard=Desechar;drop=Soltar;buy=Comprar;sell=Vender;shop=Tienda;craft=Fabricar;crafting=Fabricación;recipe=Receta
        recipes=Recetas;recipe book=Libro de recetas;gathering=Recolección;gathering tools=Útiles de recolección;tools=Herramientas
        quest=Misión;quests=Misiones;main quest=Misión principal;side quest=Misión secundaria;side quests=Misiones secundarias
        mission=Misión;missions=Misiones;objective=Objetivo;objectives=Objetivos;journal=Diario;map=Mapa;world map=Mapa del mundo
        status=Estado;stats=Estadísticas;skill=Habilidad;skills=Habilidades;ability=Habilidad;abilities=Habilidades;magic=Magia
        spell=Hechizo;spells=Hechizos;party=Grupo;formation=Formación;characters=Personajes;enemy=Enemigo;enemies=Enemigos;ally=Aliado
        allies=Aliados;boss=Jefe;leader=Líder;player=Jugador;attack=Ataque;defense=Defensa;defence=Defensa;speed=Velocidad;strength=Fuerza
        agility=Agilidad;intelligence=Inteligencia;vitality=Vitalidad;luck=Suerte;resistance=Resistencia;accuracy=Precisión;evasion=Evasión
        attacker=Atacante;defender=Defensor;supporter=Apoyo;guard=Defender;escape=Huir;flee=Huir;battle=Combate;auto battle=Combate automático
        turn=Turno;critical=Crítico;critical hit=Golpe crítico;miss=Fallo;victory=Victoria;defeat=Derrota;game over=Fin de la partida
        level up=Subida de nivel;experience=Experiencia;health=Salud;stamina=Resistencia;mana=Maná;damage=Daño;rest=Descansar;talk=Hablar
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
    """.lineSequence().flatMap { it.trim().split(';') }.filter { '=' in it }
        .associate { it.substringBefore('=') to it.substringAfter('=') }
}
