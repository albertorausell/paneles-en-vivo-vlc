package com.panelesdelmetro.valencia

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * El widget 2x1: el panel de las próximas salidas de UN andén, el que elija el
 * usuario con [WidgetConfigActivity]. Cada widget guarda su clave "est|anden"
 * en sus preferencias, así que se pueden tener varios paneles distintos.
 *
 * Los datos los pide el propio widget a FGV (no hace falta abrir la app). Como
 * el panel es en vivo, se refresca cada minuto con una alarma; `updatePeriodMillis`
 * del proveedor no sirve para eso (Android no baja de 30 minutos).
 */
class AndenWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext
        val pendiente = goAsync()
        Thread {
            try {
                ids.forEach { refrescar(app, manager, it) }
            } catch (e: Exception) {
                // sin datos: el widget se queda con lo último que pintó
            } finally {
                pendiente.finish()
            }
            Alarma.programar(app)
        }.start()
    }

    override fun onEnabled(context: Context) {
        Alarma.programar(context.applicationContext)
    }

    override fun onDisabled(context: Context) {
        Alarma.cancelar(context.applicationContext)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        val e = Prefs.leer(context).edit()
        ids.forEach { e.remove(Prefs.clave(it)) }
        e.apply()
    }

    override fun onReceive(context: Context, intent: Intent) {
        val accion = intent.action
        if (accion == Alarma.ACCION || accion == ACCION_REFRESCAR) {
            val app = context.applicationContext
            // El botón de recargar pide los datos saltándose la caché; la alarma, no.
            val forzar = accion == ACCION_REFRESCAR
            val soloEste = intent.getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
            )
            val pendiente = goAsync()
            Thread {
                try {
                    val m = AppWidgetManager.getInstance(app)
                    val ids = if (soloEste == AppWidgetManager.INVALID_APPWIDGET_ID)
                        m.getAppWidgetIds(ComponentName(app, AndenWidget::class.java))
                    else intArrayOf(soloEste)
                    if (forzar) ids.forEach { marcarCargando(app, m, it) }
                    ids.forEach { refrescar(app, m, it, forzar) }
                } catch (e: Exception) {
                } finally {
                    pendiente.finish()
                }
                Alarma.programar(app)
            }.start()
            return
        }
        super.onReceive(context, intent)
    }

    companion object {

        /** Lo que manda el botón de recargar del propio widget. */
        const val ACCION_REFRESCAR = "com.panelesdelmetro.valencia.WIDGET_RECARGAR"

        private val TZ: ZoneId = ZoneId.of("Europe/Madrid")

        /** Pinta el widget `id` con el andén que tenga guardado. */
        fun refrescar(ctx: Context, manager: AppWidgetManager, id: Int, force: Boolean = false) {
            Datos.cargar(ctx)
            Fgv.init(ctx)

            val vistas = RemoteViews(ctx.packageName, R.layout.widget_anden)
            vistas.setOnClickPendingIntent(R.id.w_raiz, abrirApp(ctx))
            vistas.setOnClickPendingIntent(R.id.w_refrescar, recargarAhora(ctx, id))

            val clave = Prefs.leer(ctx).getString(Prefs.clave(id), null)
            if (clave == null) {
                pintarAviso(vistas, "Elige un andén")
                manager.updateAppWidget(id, vistas)
                return
            }

            val est = clave.substringBefore("|")
            val anden = clave.substringAfter("|", "")
            val nombre = Datos.ESTACIONES[est] ?: est
            vistas.setTextViewText(R.id.w_est, (Topologia.nombreParada(nombre) ?: nombre).uppercase())

            try {
                val dia = LocalDate.now(TZ).toString()
                val (datos, _) = Fgv.datosEstacion(est, dia, force)
                val ahora = ZonedDateTime.now(TZ)
                for (tr in datos.trenes) {
                    tr.hora = ahora.plusMinutes(tr.minutos.toLong()).format(Topologia.HHMM)
                }
                val sentido = Topologia.agrupar(nombre, datos.trenes, datos.horario, ahora)
                    .firstOrNull { it.anden == anden }
                if (sentido == null) {
                    pintarAviso(vistas, "SIN SERVICIO")
                } else {
                    pintarTrenes(vistas, sentido.trenes)
                }
            } catch (e: Exception) {
                pintarAviso(vistas, "SIN CONEXIÓN")
            }
            manager.updateAppWidget(id, vistas)
        }

        private fun pintarTrenes(v: RemoteViews, trenes: List<Tren>) {
            val pares = listOf(
                Triple(R.id.w_fila1, intArrayOf(R.id.w_hora1, R.id.w_linia1, R.id.w_dest1), trenes.getOrNull(0)),
                Triple(R.id.w_fila2, intArrayOf(R.id.w_hora2, R.id.w_linia2, R.id.w_dest2), trenes.getOrNull(1))
            )
            for ((filaId, ids, t) in pares) {
                if (t == null) {
                    v.setViewVisibility(filaId, View.GONE)
                    continue
                }
                v.setViewVisibility(filaId, View.VISIBLE)
                v.setTextViewText(ids[0], t.hora ?: "--:--")
                v.setTextViewText(ids[1], t.linea)
                v.setTextViewText(ids[2], t.destino.uppercase())
            }
        }

        /** Sin datos: se queda la parada arriba y una fila de aviso. */
        private fun pintarAviso(v: RemoteViews, texto: String) {
            v.setViewVisibility(R.id.w_fila2, View.GONE)
            v.setViewVisibility(R.id.w_fila1, View.VISIBLE)
            v.setTextViewText(R.id.w_hora1, "")
            v.setTextViewText(R.id.w_linia1, "")
            v.setTextViewText(R.id.w_dest1, texto)
        }

        /** Mientras se traen los trenes, la flecha se atenúa. Sin esto, al pulsar no
         *  se ve nada: los horarios suelen ser los mismos y el panel no cambia. */
        private fun marcarCargando(ctx: Context, manager: AppWidgetManager, id: Int) {
            try {
                val v = RemoteViews(ctx.packageName, R.layout.widget_anden)
                v.setFloat(R.id.w_refrescar, "setAlpha", 0.3f)
                manager.partiallyUpdateAppWidget(id, v)
            } catch (e: Exception) {
            }
        }

        /** El intent que dispara el botón de recargar de ese widget. */
        private fun recargarAhora(ctx: Context, id: Int): PendingIntent {
            val i = Intent(ctx, AndenWidget::class.java)
                .setAction(ACCION_REFRESCAR)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            return PendingIntent.getBroadcast(
                ctx, id, i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun abrirApp(ctx: Context): PendingIntent {
            val i = Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return PendingIntent.getActivity(
                ctx, 0, i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}

/** Las claves "est|anden" que ha elegido el usuario, una por widget. */
object Prefs {
    private const val FICHERO = "widgets_anden"

    fun leer(ctx: Context) = ctx.getSharedPreferences(FICHERO, Context.MODE_PRIVATE)
    fun clave(idWidget: Int) = "w$idWidget"
}

/** La alarma que refresca los widgets cada minuto mientras haya alguno puesto. */
object Alarma {
    const val ACCION = "com.panelesdelmetro.valencia.WIDGET_REFRESCO"
    private const val INTERVALO_MS = 60_000L

    fun programar(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        // `set` es inexacto a propósito: no hace falta precisión al segundo y así
        // no pide permisos de alarmas exactas (Android 12+).
        am.set(AlarmManager.RTC, System.currentTimeMillis() + INTERVALO_MS, intento(ctx))
    }

    fun cancelar(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(intento(ctx))
    }

    private fun intento(ctx: Context): PendingIntent {
        val i = Intent(ctx, AndenWidget::class.java).setAction(ACCION)
        return PendingIntent.getBroadcast(
            ctx, 0, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
