package com.panelesdelmetro.valencia

import android.content.Context
import org.json.JSONObject

/**
 * Datos estaticos de la red, leidos de los JSON que van dentro del APK
 * (los mismos que usaba el backend: lineas, estaciones y coordenadas).
 */
object Datos {

    val LINEAS = LinkedHashMap<String, List<String>>()   // "1" -> [parada, parada, ...]
    val ESTACIONES = LinkedHashMap<String, String>()     // "41" -> "Benimàmet"
    val COORDS = HashMap<String, Pair<Double, Double>>() // "Benimàmet" -> (lat, lon)

    val LINEAS_DE = HashMap<String, MutableList<String>>()  // parada -> [lineas que pasan]
    val VECINOS = HashMap<String, MutableSet<String>>()     // red de paradas contiguas

    @Volatile private var cargado = false

    fun cargar(ctx: Context) {
        if (cargado) return
        synchronized(this) {
            if (cargado) return
            LINEAS.clear(); ESTACIONES.clear(); COORDS.clear()
            LINEAS_DE.clear(); VECINOS.clear()

            val lin = JSONObject(leer(ctx, "data/lineas.json"))
            for (k in lin.keys()) {
                val arr = lin.getJSONArray(k)
                val l = ArrayList<String>(arr.length())
                for (i in 0 until arr.length()) l.add(arr.getString(i))
                LINEAS[k] = l
            }
            val est = JSONObject(leer(ctx, "data/estaciones.json"))
            for (k in est.keys()) ESTACIONES[k] = est.getString(k)
            val co = JSONObject(leer(ctx, "data/coords.json"))
            for (k in co.keys()) {
                val a = co.getJSONArray(k)
                COORDS[k] = Pair(a.getDouble(0), a.getDouble(1))
            }

            // nombre de parada -> lineas que pasan (ordenadas por numero de linea)
            for ((linea, paradas) in LINEAS) {
                for (p in paradas) {
                    val lista = LINEAS_DE.getOrPut(p) { ArrayList() }
                    if (!lista.contains(linea)) lista.add(linea)
                }
            }
            for (lista in LINEAS_DE.values) lista.sortBy { it.toInt() }

            // red: dos paradas son vecinas si son contiguas en alguna linea
            for (paradas in LINEAS.values) {
                for (i in 0 until paradas.size - 1) {
                    val a = paradas[i]
                    val b = paradas[i + 1]
                    VECINOS.getOrPut(a) { HashSet() }.add(b)
                    VECINOS.getOrPut(b) { HashSet() }.add(a)
                }
            }
            cargado = true
        }
    }

    private fun leer(ctx: Context, path: String): String =
        ctx.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
}
