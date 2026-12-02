package com.panelesdelmetro.valencia

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Construye las respuestas JSON que consume la interfaz. Es el equivalente a
 * los endpoints /api/objetos y /api/paneles del backend Python, con el mismo
 * contrato exacto, para no tocar ni una linea del HTML.
 */
object Api {

    private val TZ: ZoneId = ZoneId.of("Europe/Madrid")

    private data class Obj(
        val est: String,
        val nombre: String,
        val anden: String,
        val destinos: List<String>
    )

    fun listaObjetos(): String {
        val objs = ArrayList<Obj>()
        for ((estId, nombre) in Datos.ESTACIONES) {
            for (pl in Topologia.plataformas(nombre)) {
                objs.add(
                    Obj(
                        est = estId,
                        nombre = Topologia.nombreParada(nombre) ?: nombre,
                        anden = "c${pl.corr}-${pl.clave}",
                        destinos = Topologia.destinosAnden(nombre, pl.terminos).map {
                            Topologia.nombreParada(it) ?: it
                        }
                    )
                )
            }
        }
        objs.sortWith(compareBy({ it.nombre.lowercase() }, { it.anden }))

        val arr = JSONArray()
        for (o in objs) {
            val jo = JSONObject()
            jo.put("est", o.est)
            jo.put("nombre", o.nombre)
            jo.put("anden", o.anden)
            jo.put("destinos", JSONArray(o.destinos))
            arr.put(jo)
        }
        return JSONObject().put("objetos", arr).toString()
    }

    fun panelEstacion(estacionId: String, force: Boolean): JSONObject {
        val nombre = Datos.ESTACIONES[estacionId] ?: estacionId
        val panel = JSONObject()
        panel.put("id", estacionId)
        panel.put("nombre", Topologia.nombreParada(nombre))
        val sentidos = JSONArray()
        var error: String? = null
        var ts = 0L
        try {
            val dia = LocalDate.now(TZ).toString()
            val (datos, t) = Fgv.datosEstacion(estacionId, dia, force)
            ts = t
            val ahora = ZonedDateTime.now(TZ)
            for (tr in datos.trenes) {
                tr.hora = ahora.plusMinutes(tr.minutos.toLong()).format(Topologia.HHMM)
            }
            for (s in Topologia.agrupar(nombre, datos.trenes, datos.horario, ahora)) {
                val js = JSONObject()
                js.put("anden", s.anden)
                js.put("destinos", JSONArray(s.destinos.map { Topologia.nombreParada(it) ?: it }))
                val jt = JSONArray()
                for (tr in s.trenes) {
                    val o = JSONObject()
                    o.put("linea", tr.linea)
                    o.put("destino", Topologia.nombreParada(tr.destino))
                    o.put("minutos", tr.minutos)
                    o.put("hora", tr.hora ?: "")
                    if (tr.programado) o.put("programado", true)
                    jt.put(o)
                }
                js.put("trenes", jt)
                js.put("total", s.total)
                js.put("programado", s.programado)
                sentidos.put(js)
            }
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
        panel.put("sentidos", sentidos)
        panel.put("error", error ?: JSONObject.NULL)
        if (error == null && ts > 0) {
            panel.put(
                "datos_de",
                ZonedDateTime.ofInstant(Instant.ofEpochMilli(ts), TZ).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
            )
        }
        return panel
    }

    fun snapshot(ids: List<String>, force: Boolean): String {
        val ahora = ZonedDateTime.now(TZ)
        val paneles = JSONArray()
        for (i in ids) paneles.put(panelEstacion(i, force))
        val o = JSONObject()
        o.put("generado", ahora.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
        o.put("hora", ahora.format(Topologia.HHMM))
        o.put("paneles", paneles)
        return o.toString()
    }
}
