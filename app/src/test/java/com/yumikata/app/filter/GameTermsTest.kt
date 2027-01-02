package com.yumikata.app.filter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** Vocabulario de videojuegos: nombres compuestos, palabras de varios sentidos y quién manda. */
class GameTermsTest {

    @Test fun `de quien es un objeto`() {
        for ((said, want) in mapOf(
            "Reaper's Scythe" to "Guadaña de la Parca", "Hunter's Bow" to "Arco del cazador", "Alchemist's Staff" to "Bastón del alquimista",
            "Fairy's Blessing" to "Bendición del hada", "Warrior's Sword" to "Espada del guerrero", "Knight's Shield" to "Escudo del caballero",
            "Dragon's Fang" to "Colmillo de dragón", "Witch's Hat" to "Sombrero de bruja", "Mage's Robe" to "Túnica de mago", "King's Crown" to "Corona del rey",
            "Reaper’s Scythe" to "Guadaña de la Parca", "Reaper` s Scythe" to "Guadaña de la Parca", "Reapers Scythe" to "Guadaña de la Parca",
            "Hunters' Bow" to "Arco del cazador", "Hunter's Iron Bow +2" to "Arco de hierro del cazador +2",
        )) {
            GameTerms.look("prueba", listOf("Weapons", "Inventory"))
            assertEquals(said, want, GameTerms.find(said))
        }
        for (unknown in listOf("Reaper", "Reaper's", "Ryza's Staff", "The king's sword is lost", "It's a sword", "King's Speech")) {
            assertNull(unknown, GameTerms.find(unknown))
        }
    }

    /** Si la persona, o la pantalla, dice que Reaper es alguien, nadie lo convierte en la Parca. */
    @Test fun `un nombre protegido manda sobre el posesivo`() {
        val mine = TextFilter.parseGlossary("Reaper")
        assertNull(TextFilter.direct("Reaper's Scythe", mine, "es"))
        assertNull(TextFilter.direct("Reaper's Scythe", listOf(TextFilter.Term("Reaper", "Reaper", contextual = true)), "es"))
        assertEquals("Hoz de Reaper", TextFilter.direct("Reaper's Scythe", TextFilter.parseGlossary("Reaper's Scythe=Hoz de Reaper"), "es"))
        assertEquals("GUADAÑA DE LA PARCA", TextFilter.direct("REAPER'S SCYTHE", emptyList(), "es"))
    }

    @Before fun empty() = GameTerms.look("", emptyList()).also { GameTerms.look("prueba", emptyList()) }

    private fun es(label: String, glossary: String = "") = TextFilter.direct(label, TextFilter.parseGlossary(glossary), "es")
    private fun screen(vararg labels: String) = GameTerms.look("juego", labels.toList())

    @Test fun `los nombres compuestos llevan el orden y la concordancia del español`() {
        val cases = """
            Handmade Staff=Bastón hecho a mano;Iron Axe=Hacha de hierro;Fishing Rod=Caña de pescar;Weathered Sword=Espada desgastada
            Leather Armor=Armadura de cuero;Healing Potion=Poción curativa;Critical Hit=Golpe crítico;Gathering Tools=Herramientas de recolección
            Voice Volume=Volumen de voz;Photo Mode=Modo foto;Event Log=Registro de eventos
            Weathered Iron Sword=Espada de hierro desgastada;Rusty Daggers=Dagas oxidadas;Old Fishing Rod=Caña de pescar vieja;Iron Fishing Rods=Cañas de pescar de hierro
            Small Healing Potions=Pociones curativas pequeñas;Enchanted Leather Boots=Botas de cuero encantadas;Silver Keys=Llaves de plata;Broken Gauntlets=Guanteletes rotos
            Ancient Map=Mapa antiguo;Steel Knives=Cuchillos de acero;Iron Sword +2=Espada de hierro +2;Wooden Arrow x20=Flecha de madera x20;Healing Potion (5)=Poción curativa (5)
            IRON SHIELD=ESCUDO DE HIERRO;Music Volume=Volumen de música;Weapon Type=Tipo de arma
            鉄の剣=Espada de hierro;革の盾=Escudo de cuero;古びた剣=Espada desgastada;釣り竿=Caña de pescar;炎の杖=Bastón de fuego;写真モード=Modo foto;採集道具=Herramientas de recolección;ボイス音量=Volumen de voz
        """.trimIndent().lines().flatMap { it.split(';') }.map { it.substringBefore('=') to it.substringAfter('=') }
        assertEquals(cases.map { it.second }, cases.map { es(it.first) ?: "(motor) ${it.first}" })
    }

    /** «Dash» salía como «Sal»: una palabra suelta, sin contexto para el motor. Dentro de una frase decide él. */
    @Test fun `acciones, movimiento y mando`() {
        val cases = """
            Dash=Correr;DASH=CORRER;Sprint=Correr;Run=Correr;Walk=Caminar;Jump=Saltar;Dodge=Esquivar;Crouch=Agacharse;Climb=Trepar;Pick Up=Recoger;Throw=Lanzar
            Lock On=Fijar objetivo;Dash Attack=Ataque en carrera;Zoom In=Acercar;Camera Sensitivity=Sensibilidad de la cámara;Left Stick=Palanca izquierda;Vibration=Vibración
            Equip=Equipar;Unequip=Quitar;Drop=Soltar;Drop Item=Soltar objeto;Ammo=Munición;Belt=Cinturón;Earrings=Pendientes;Key Bindings=Asignación de teclas
        """.trimIndent().lines().flatMap { it.split(';') }.map { it.substringBefore('=') to it.substringAfter('=') }
        assertEquals(cases.map { it.second }, cases.map { es(it.first) ?: "(motor) ${it.first}" })
        for (said in listOf("A dash of salt", "Dash to the exit before it closes!", "Roll", "Mount")) assertNull(said, es(said))
        screen("Jump", "Dodge", "Interact")
        assertEquals(listOf("Rodar", "Montar"), listOf(es("Roll"), es("Mount")))
        assertEquals("el glosario manda", "Embestida", es("Dash", "Dash=Embestida"))
    }

    @Test fun `los objetos corrientes de cualquier juego`() {
        val cases = """
            Fresh Berry=Baya fresca;Rainbow Grape=Uva arcoíris;Nameless Grass=Hierba sin nombre;Animal Hide=Piel de animal;Pretty Shell=Concha bonita;Shell Pearl=Perla de concha
            Handmade Staff=Bastón hecho a mano;Iron Axe=Hacha de hierro;Fishing Rod=Caña de pescar;Beast Fang=Colmillo de bestia;Sandstone=Arenisca;Weathered Sword=Espada desgastada
            Amatite Ore=Mineral de amatita;Eroded Stone=Piedra erosionada;Firestone Fragment=Fragmento de piedra de fuego;Honey Ant=Hormiga de miel;Bird Feather=Pluma de pájaro
            Fresh Berries=Bayas frescas;Rainbow Grapes=Uvas arcoíris;Nameless Dirt=Tierra sin nombre;Broken Lantern=Farol roto;Burnt Bread=Pan quemado;Spider Web=Telaraña;Common Socks=Calcetines comunes
            Dragon Scale=Escama de dragón;Turtle Shell=Caparazón de tortuga;Clear Water=Agua transparente;Frozen Tear=Lágrima congelada;Night Orchid=Orquídea nocturna;Ring of Fire=Anillo de fuego
            新鮮なベリー=Baya fresca;虹色のぶどう=Uva arcoíris;名もなき草=Hierba sin nombre;動物の皮=Piel de animal;きれいな貝殻=Concha bonita;獣の牙=Colmillo de bestia;砂岩=Arenisca;亀の甲羅=Caparazón de tortuga
        """.trimIndent().lines().flatMap { it.split(';') }.map { it.substringBefore('=') to it.substringAfter('=') }
        assertEquals(cases.map { it.second }, cases.map { es(it.first) ?: "(motor) ${it.first}" })
    }

    @Test fun `los sentidos de piel, concha, escama y sello`() {
        screen("Iron Ore x3", "Potion"); assertEquals(listOf("Piel", "Concha", "Escama", "Sello"), listOf("Hide", "Shell", "Scale", "Seal").map { es(it) })
        screen("Confirm", "Cancel", "Graphics"); assertEquals(listOf("Ocultar", "Escala", "Sellar"), listOf("Hide", "Scale", "Seal").map { es(it) })
        assertEquals("Escala de la interfaz", es("UI Scale"))
    }

    @Test fun `un nombre de persona que tambien es un objeto solo se traduce entre objetos`() {
        screen("Hello there"); GameTerms.look("otro", listOf("Hello")); assertNull(es("Ruby"))
        screen("Iron Ore x3"); assertEquals("Rubí", es("Ruby"))
    }

    @Test fun `lo que no se entiende entero lo traduce el motor`() {
        for (t in listOf("Sword Coast", "The iron sword broke", "Iron Maiden", "Take the healing potion", "鉄の剣を手に入れた", "Potion Seller"))
            assertNull(t, es(t))
    }

    @Test fun `el sentido lo da la pantalla`() {
        screen("Weapons", "Iron Sword", "Bow", "Staff"); assertEquals("Bastón", es("Staff")); assertEquals("Arco", es("Bow"))
        screen("Director", "Programmers", "Staff"); assertEquals("Personal", es("Staff"))
        screen("Confirm", "Cancel", "Switch", "Current"); assertEquals("Cambiar", es("Switch")); assertEquals("Actual", es("Current"))
        screen("Iron Ore x3", "Copper Coin", "Switch"); assertEquals("Interruptor", es("Switch"))
        screen("Helmet", "Gloves", "Chest", "Legs"); assertEquals("Pecho", es("Chest"))
        screen("Potion", "Wooden Box", "Chest"); assertEquals("Cofre", es("Chest"))
        assertEquals("Guardar", es("Save")); assertEquals("Grupo", es("Party")); assertEquals("Habilidad", es("Skill"))
    }

    @Test fun `sin pistas decide el motor, y lo ultimo que se supo vale dentro del mismo juego`() {
        assertNull(es("Staff"))
        screen("Weapons", "Iron Sword")
        screen("Hello there, traveler")
        assertEquals("Bastón", es("Staff"))
        GameTerms.look("otro juego", listOf("Hello"))
        assertNull(es("Staff"))
    }

    @Test fun `manda el glosario de la persona, tambien sobre una parte`() {
        screen("Weapons", "Iron Sword")
        assertEquals("Cayado", es("Staff", "Staff=Cayado"))
        assertNull(es("Handmade Staff", "Staff=Cayado"))
        assertEquals("Bastón hecho a mano", es("Handmade Staff", "Staff=Bastón"))
        assertNull(es("Crystal Sword", "Crystal"))
        // Nunca por un trozo de palabra.
        assertEquals("Espada de hierro", es("Iron Sword", "Iro=Color"))
    }

    @Test fun `la forma breve solo sale de una etiqueta que la tiene`() {
        assertEquals("Registro", GameTerms.short("Event Log", "Registro de eventos"))
        assertEquals("REGISTRO", GameTerms.short("EVENT LOG", "REGISTRO DE EVENTOS"))
        assertNull(GameTerms.short("Event Log", "Crónica"))
        assertNull(GameTerms.short("Iron Sword", "Espada de hierro"))
    }

    @Test fun `el nombre que el motor deja igual va detras`() {
        assertEquals("Trigo de Wasser", GameTerms.ofName("Wasser Wheat", "Wasser Trigo"))
        assertEquals("Espada de hierro de Kael", GameTerms.ofName("Kael Iron Sword", "Kael Espada de Hierro."))
        // Se tradujo, o no se sabe qué es lo demás.
        for ((said, got) in listOf("Fresh Wheat" to "Trigo fresco", "Wasser Wheat" to "Trigo de agua", "Wasser Road" to "Wasser Camino", "Wasser" to "Wasser", "Iron Sword" to "Iron Espada")) {
            assertNull(said, GameTerms.ofName(said, got))
        }
    }

    @Test fun `una letra perdida solo se repone si no cabe duda`() {
        for ((read, want) in mapOf(
            "Snake Slouh" to "Snake Slough", "Pretty Shel" to null, "Ashen Sannd" to null, "Heallng Potion" to "Healing Potion", "LEATHER HELMT" to "LEATHER HELMET",
            // «Shel» es corta, faltan varias letras, un nombre, una cifra, una palabra corta o una sola: se queda como se leyó.
            "Aite Ore" to null, "Wasser Wheat" to null, "Shel" to null, "Helmt" to null, "Iron Swor" to null, "Helmt 2" to null, "Return the helmt" to null, "Iron Sword" to null,
        )) assertEquals(read, want, GameTerms.repair(read))
    }

    @Test fun `ashen y slough`() {
        assertEquals("Arena cenicienta", es("Ashen Sand")); assertEquals("Muda de serpiente", es("Snake Slough"))
        assertEquals("Mineral de amatita", es("Amatite Ore")); assertEquals("Concha bonita", es("Pretty Shell"))
    }
}
