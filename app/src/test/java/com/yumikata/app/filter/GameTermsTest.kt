package com.yumikata.app.filter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** Vocabulario de videojuegos: nombres compuestos, palabras de varios sentidos y quién manda. */
class GameTermsTest {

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
}
