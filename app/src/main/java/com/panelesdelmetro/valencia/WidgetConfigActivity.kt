package com.panelesdelmetro.valencia

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import org.json.JSONObject
import java.text.Normalizer

/**
 * La pantalla que sale al poner el widget: se elige el par parada -> destinación
 * (el andén) y se guarda con la clave "est|anden" en las preferencias del widget.
 * Si el usuario sale sin elegir, el widget no se coloca (RESULT_CANCELED).
 */
class WidgetConfigActivity : Activity() {

    private var idWidget = AppWidgetManager.INVALID_APPWIDGET_ID

    private val claves = ArrayList<String>()
    private val nombres = ArrayList<String>()
    private val destinos = ArrayList<String>()

    private lateinit var lista: ListView

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        setResult(RESULT_CANCELED)
        setContentView(R.layout.actividad_widget)
        // La lista y el título se apartan de la barra de estado del móvil.
        aSangreConMargenes(findViewById<View>(android.R.id.content))

        idWidget = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (idWidget == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        Datos.cargar(this)
        leerObjetos()

        lista = findViewById(R.id.w_lista)
        val buscar = findViewById<EditText>(R.id.w_buscar)
        pintar("")

        buscar.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { pintar(s?.toString() ?: "") }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        lista.setOnItemClickListener { _, _, posicion, _ ->
            val elegida = claves[(lista.adapter.getItem(posicion) as Int)]
            Prefs.leer(this).edit().putString(Prefs.clave(idWidget), elegida).apply()
            val m = AppWidgetManager.getInstance(this)
            val ctx = applicationContext
            Thread { AndenWidget.refrescar(ctx, m, idWidget) }.start()
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, idWidget))
            finish()
        }
    }

    /** La misma lista de pares que usa la app, ya ordenada alfabéticamente. */
    private fun leerObjetos() {
        try {
            val arr = JSONObject(Api.listaObjetos()).getJSONArray("objetos")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val ds = o.getJSONArray("destinos")
                val lista = (0 until ds.length()).map { ds.getString(it) }
                claves.add(o.getString("est") + "|" + o.getString("anden"))
                nombres.add(o.getString("nombre"))
                destinos.add(lista.joinToString(" · "))
            }
        } catch (e: Exception) {
            // sin lista no hay nada que elegir
        }
    }

    private fun pintar(filtro: String) {
        val q = normalizar(filtro)
        val filas = ArrayList<Int>()
        for (i in claves.indices) {
            if (q.isNotEmpty() && !normalizar(nombres[i]).contains(q)) continue
            filas.add(i)
        }
        lista.adapter = Adaptador(filas)
    }

    private fun normalizar(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    private inner class Adaptador(private val filas: List<Int>) : BaseAdapter() {
        override fun getCount(): Int = filas.size
        override fun getItem(position: Int): Any = filas[position]
        override fun getItemId(position: Int): Long = filas[position].toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: layoutInflater.inflate(android.R.layout.simple_list_item_2, parent, false)
            val i = filas[position]
            v.findViewById<TextView>(android.R.id.text1).text = nombres[i]
            v.findViewById<TextView>(android.R.id.text2).text = destinos[i]
            return v
        }
    }
}
