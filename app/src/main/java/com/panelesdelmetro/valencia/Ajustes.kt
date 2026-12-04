package com.panelesdelmetro.valencia

import android.app.Activity
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * La app va a sangre: desde Android 15 el sistema ya no aparta el contenido de
 * la barra de estado ni de la de navegación (y en las versiones nuevas da igual
 * lo que pidamos, el dibujado es a sangre). Así que el contenido se aparta a
 * mano: los márgenes de las barras del sistema y del teclado se suman como
 * relleno de la vista de arriba. Sin esto, la cabecera se mete debajo del reloj
 * del móvil.
 */
fun Activity.aSangreConMargenes(vista: View) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    ViewCompat.setOnApplyWindowInsetsListener(vista) { v, insets ->
        val barras = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        val teclado = if (insets.isVisible(WindowInsetsCompat.Type.ime()))
            insets.getInsets(WindowInsetsCompat.Type.ime()).bottom else 0
        v.setPadding(barras.left, barras.top, barras.right, maxOf(barras.bottom, teclado))
        insets
    }
    ViewCompat.requestApplyInsets(vista)
}
