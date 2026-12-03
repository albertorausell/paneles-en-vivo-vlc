package com.panelesdelmetro.valencia

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Agrupacion de los trenes por anden. FGV no manda un campo "sentido": de cada
 * tren solo da linea + destino + minutos. El anden se deduce en dos pasos:
 *  1) corredor: lineas que comparten anden (parada contigua en comun);
 *  2) direccion: la parada contigua hacia la que sale el tren (por coordenadas).
 * Es un port literal del backend Python que ya funcionaba.
 */
object Topologia {

    const val MAX_POR_SENTIDO = 4
    const val MIN_POR_SENTIDO = 4
    const val MARGEN_DUP = 180L
    const val UMBRAL_RUMBO = 60.0
    private val OCTANTES = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    data class Plataforma(
        val corr: Int,
        val vecinos: List<String>,
        val clave: String,
        val terminos: List<Pair<String, String>>
    )

    class Sentido(
        val anden: String,
        val destinos: List<String>,
        var trenes: MutableList<Tren>,
        var total: Int,
        var programado: Boolean
    )

    // ----- red de paradas -----

    fun distancia(origen: String, destino: String): Int {
        if (origen == destino) return 0
        val vec = Datos.VECINOS
        if (!vec.containsKey(origen) || !vec.containsKey(destino)) return 999
        val vistos = HashSet<String>()
        vistos.add(origen)
        val cola = ArrayDeque<Pair<String, Int>>()
        cola.add(origen to 0)
        while (cola.isNotEmpty()) {
            val (nodo, d) = cola.removeFirst()
            for (w in vec[nodo] ?: emptySet()) {
                if (w == destino) return d + 1
                if (vistos.add(w)) cola.add(w to (d + 1))
            }
        }
        return 999
    }

    fun primerPaso(origen: String, destino: String): String? {
        val vec = Datos.VECINOS
        if (origen == destino || !vec.containsKey(origen) || !vec.containsKey(destino)) return null
        val vistos = HashSet<String>()
        vistos.add(origen)
        val cola = ArrayDeque<Pair<String, String>>()
        for (v in vec[origen]!!) {
            vistos.add(v)
            cola.add(v to v)
        }
        while (cola.isNotEmpty()) {
            val (nodo, primero) = cola.removeFirst()
            if (nodo == destino) return primero
            for (w in vec[nodo] ?: emptySet()) {
                if (vistos.add(w)) cola.add(w to primero)
            }
        }
        return null
    }

    fun sentidoRed(origen: String, destino: String): String? {
        val linsO = (Datos.LINEAS_DE[origen] ?: emptyList()).toSet()
        val linsD = (Datos.LINEAS_DE[destino] ?: emptyList()).toSet()
        if (linsO.isEmpty() || linsD.isEmpty()) return primerPaso(origen, destino)
        val inter = Datos.LINEAS_DE.entries
            .filter { (p, ls) ->
                val s = ls.toSet()
                p != origen && p != destino && s.any { it in linsO } && s.any { it in linsD }
            }
            .map { it.key }
        if (inter.isEmpty()) return primerPaso(origen, destino)
        val mejor = inter.minByOrNull { distancia(origen, it) } ?: return primerPaso(origen, destino)
        return primerPaso(origen, mejor)
    }

    fun clasifica(nombre: String, linea: String, destino: String): Pair<String?, String> {
        val orden = Datos.LINEAS[linea]
        if (orden != null) {
            val i = orden.indexOf(nombre)
            val j = orden.indexOf(destino)
            if (i >= 0 && j >= 0 && j != i) {
                val nxt = if (j > i) orden[i + 1] else orden[i - 1]
                return nxt to linea
            }
        }
        for ((l2, orden2) in Datos.LINEAS) {
            val i = orden2.indexOf(nombre)
            val j = orden2.indexOf(destino)
            if (i >= 0 && j >= 0 && j != i) {
                val nxt = if (j > i) orden2[i + 1] else orden2[i - 1]
                return nxt to l2
            }
        }
        return sentidoRed(nombre, destino) to linea
    }

    // ----- geometria -----

    fun rumbo(a: String, b: String): Double {
        val (la, lo) = Datos.COORDS[a]!!
        val (lb, lob) = Datos.COORDS[b]!!
        val x = (lob - lo) * cos(Math.toRadians((la + lb) / 2.0))
        val y = lb - la
        return (Math.toDegrees(atan2(x, y)) + 360.0) % 360.0
    }

    fun difAng(a: Double, b: Double): Double {
        val d = abs(a - b) % 360.0
        return minOf(d, 360.0 - d)
    }

    fun octante(rumbos: List<Double>): String {
        val x = rumbos.sumOf { cos(Math.toRadians(it)) }
        val y = rumbos.sumOf { sin(Math.toRadians(it)) }
        val r = (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
        return OCTANTES[(((r + 22.5) % 360.0) / 45.0).toInt()]
    }

    // ----- topologia de andenes -----

    fun corredores(nombre: String): List<List<String>> {
        val vec = HashMap<String, Set<String>>()
        for ((lin, orden) in Datos.LINEAS) {
            val i = orden.indexOf(nombre)
            if (i >= 0) {
                val s = HashSet<String>()
                if (i > 0) s.add(orden[i - 1])
                if (i + 1 < orden.size) s.add(orden[i + 1])
                vec[lin] = s
            }
        }
        val padre = HashMap<String, String>()
        for (l in vec.keys) padre[l] = l

        fun find(x0: String): String {
            var x = x0
            while (padre[x] != x) {
                padre[x] = padre[padre[x]!!]!!
                x = padre[x]!!
            }
            return x
        }

        val lineas = vec.keys.toList()
        for (a in lineas.indices) {
            for (b in a + 1 until lineas.size) {
                val la = lineas[a]
                val lb = lineas[b]
                if (vec[la]!!.any { it in vec[lb]!! }) padre[find(la)] = find(lb)
            }
        }
        val grupos = LinkedHashMap<String, MutableList<String>>()
        for (l in lineas) grupos.getOrPut(find(l)) { ArrayList() }.add(l)
        return grupos.values.map { it.toList() }
    }

    fun terminos(nombre: String, lineas: List<String>, vecinos: List<String>): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        for (l in lineas) {
            val orden = Datos.LINEAS[l] ?: continue
            val i = orden.indexOf(nombre)
            if (i < 0) continue
            // los DOS lados: donde la via gira, los dos vecinos caen en el mismo
            // anden y el panel sirve las dos direcciones (À Punt, Pont de Fusta,
            // Cabanyal), asi que hay que listar los dos terminos.
            if (i + 1 < orden.size && vecinos.contains(orden[i + 1])) out.add(l to orden.last())
            if (i - 1 >= 0 && vecinos.contains(orden[i - 1])) out.add(l to orden.first())
        }
        return out
    }

    fun plataformas(nombre: String): List<Plataforma> {
        val corredores = corredores(nombre)
        val plats = ArrayList<Plataforma>()
        for ((idx, ls) in corredores.withIndex()) {
            val vecinos = ArrayList<String>()
            for (l in ls) {
                val orden = Datos.LINEAS[l] ?: continue
                val i = orden.indexOf(nombre)
                for (j in intArrayOf(i - 1, i + 1)) {
                    if (j in 0 until orden.size && !vecinos.contains(orden[j])) vecinos.add(orden[j])
                }
            }
            val conR = ArrayList<Pair<String, Double>>()
            val sinR = ArrayList<String>()
            for (v in vecinos) {
                if (Datos.COORDS.containsKey(nombre) && Datos.COORDS.containsKey(v)) {
                    conR.add(v to rumbo(nombre, v))
                } else {
                    sinR.add(v)
                }
            }
            conR.sortBy { it.second }
            val clusters = ArrayList<MutableList<Pair<String, Double>>>()
            for (par in conR) {
                if (clusters.isNotEmpty() &&
                    difAng(par.second, clusters.last().last().second) <= UMBRAL_RUMBO
                ) {
                    clusters.last().add(par)
                } else {
                    clusters.add(mutableListOf(par))
                }
            }
            for (cl in clusters) {
                val vs = cl.map { it.first }
                plats.add(Plataforma(idx, vs, octante(cl.map { it.second }), terminos(nombre, ls, vs)))
            }
            for (v in sinR) plats.add(Plataforma(idx, listOf(v), v, terminos(nombre, ls, listOf(v))))
        }
        return plats
    }

    fun destinosAnden(nombre: String, terminos: List<Pair<String, String>>): List<String> {
        val vistos = LinkedHashMap<String, Int>()
        for ((lin, term) in terminos) {
            val orden = Datos.LINEAS[lin] ?: emptyList()
            val dist = if (orden.contains(nombre) && orden.contains(term)) {
                abs(orden.indexOf(term) - orden.indexOf(nombre))
            } else 0
            val prev = vistos[term]
            if (prev == null || dist > prev) vistos[term] = dist
        }
        return vistos.keys.sortedByDescending { vistos[it] ?: 0 }
    }

    fun proximasProgramadas(
        horario: Map<String, List<Pair<Int, Int>>>,
        terminos: List<Pair<String, String>>,
        ahora: ZonedDateTime,
        n: Int,
        desde: ZonedDateTime? = null
    ): List<Triple<ZonedDateTime, String, String>> {
        val d = desde ?: ahora
        val unicos = LinkedHashMap<String, String>()
        for ((lin, term) in terminos) unicos.putIfAbsent(term, lin)
        val cand = ArrayList<Triple<ZonedDateTime, String, String>>()
        for ((term, lin) in unicos) {
            for ((h, m) in horario[term] ?: emptyList()) {
                val t = ahora.withHour(h).withMinute(m).withSecond(0).withNano(0)
                if (!t.isBefore(d)) cand.add(Triple(t, lin, term))
            }
        }
        cand.sortWith(compareBy({ it.first }, { it.second }, { it.third }))
        return cand.take(n)
    }

    fun agrupar(
        nombre: String,
        trenes: List<Tren>,
        horario: Map<String, List<Pair<Int, Int>>>,
        ahora: ZonedDateTime
    ): List<Sentido> {
        val corredores = corredores(nombre)
        val corrDe = HashMap<String, Int>()
        for ((idx, ls) in corredores.withIndex()) for (l in ls) corrDe[l] = idx

        val grupos = HashMap<Pair<Int, String>, MutableList<Tren>>()
        for (t in trenes) {
            val (clave, linEf) = clasifica(nombre, t.linea, t.destino)
            if (clave == null) continue
            val corr = corrDe[linEf] ?: -1
            grupos.getOrPut(corr to clave) { ArrayList() }.add(t)
        }

        val salida = ArrayList<Sentido>()
        for (pl in plataformas(nombre)) {
            val trenesG = ArrayList<Tren>()
            for (v in pl.vecinos) trenesG.addAll(grupos[pl.corr to v] ?: emptyList())
            val total = trenesG.size
            trenesG.sortWith(compareBy({ it.minutos }, { it.linea }, { it.destino }))
            val g = trenesG.take(MAX_POR_SENTIDO).toMutableList()
            val ds = destinosAnden(nombre, pl.terminos)

            val bloque = Sentido("c${pl.corr}-${pl.clave}", ds, g, total, false)
            if (g.isEmpty()) {
                val prog = proximasProgramadas(horario, pl.terminos, ahora, MAX_POR_SENTIDO)
                if (prog.isNotEmpty()) {
                    bloque.trenes = prog.map { (t, lin, term) ->
                        Tren(lin, term, ChronoUnit.MINUTES.between(ahora, t).toInt(), t.format(HHMM), true)
                    }.toMutableList()
                    bloque.total = prog.size
                    bloque.programado = true
                }
            } else if (g.size < MIN_POR_SENTIDO) {
                val corte = g.maxOf { ahora.plusMinutes(it.minutos.toLong()) }
                val enVivo = g.map { it.destino to ahora.plusMinutes(it.minutos.toLong()) }
                val prog = proximasProgramadas(horario, pl.terminos, ahora, MAX_POR_SENTIDO, corte.plusSeconds(1))
                for ((t, lin, term) in prog) {
                    if (bloque.trenes.size >= MIN_POR_SENTIDO) break
                    if (enVivo.any { (d, tt) -> d == term && abs(ChronoUnit.SECONDS.between(tt, t)) <= MARGEN_DUP }) continue
                    bloque.trenes.add(Tren(lin, term, ChronoUnit.MINUTES.between(ahora, t).toInt(), t.format(HHMM), true))
                }
                bloque.trenes.sortWith(compareBy({ it.minutos }, { it.linea }, { it.destino }))
                bloque.total = maxOf(bloque.total, bloque.trenes.size)
            }
            salida.add(bloque)
        }
        salida.sortBy { if (it.trenes.isNotEmpty()) it.trenes[0].minutos else 999 }
        return salida
    }

    /** "Seminari - CEU" -> "Seminari-CEU": se limpia al mostrar, no en los datos. */
    fun nombreParada(nombre: String?): String? =
        if (nombre == null) null else Regex("\\s*-\\s*").replace(nombre, "-")
}
