package com.panelesdelmetro.valencia

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import java.io.ByteArrayInputStream

/**
 * La app entera: un WebView que carga la interfaz desde los assets y un
 * interceptor que responde a las rutas /api/... con los datos que pide a FGV el motor
 * Kotlin. No hay servidor: el "backend" vive dentro del APK.
 */
class MainActivity : Activity() {

    private lateinit var web: WebView
    private lateinit var loader: WebViewAssetLoader

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Datos.cargar(this)
        Fgv.init(this)

        loader = WebViewAssetLoader.Builder()
            .addPathHandler("/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        web = WebView(this)
        web.setBackgroundColor(0xFF0C0D11.toInt())   // el mismo fondo que la página
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true          // localStorage: favoritos y plegados
            mediaPlaybackRequiresUserGesture = false
            cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
        }
        web.webViewClient = object : WebViewClientCompat() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                val url = request.url
                val path = url.path ?: ""
                if (path.startsWith("/api/")) return atiendeApi(url)
                return loader.shouldInterceptRequest(url)
            }
        }

        setContentView(web)
        // El contenido se aparta de la barra de estado y de la de navegación.
        aSangreConMargenes(web)
        web.loadUrl("https://appassets.androidplatform.net/index.html")
    }

    private fun atiendeApi(url: Uri): WebResourceResponse {
        val path = url.path ?: ""
        val body = try {
            when (path) {
                "/api/objetos" -> Api.listaObjetos()
                "/api/paneles" -> {
                    val raw = url.getQueryParameter("est") ?: ""
                    val ids = raw.split(",", " ")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() && Datos.ESTACIONES.containsKey(it) }
                    val force = (url.getQueryParameter("refresh") ?: "0")
                        .lowercase() in setOf("1", "true", "si")
                    Api.snapshot(ids, force)
                }
                else -> "{}"
            }
        } catch (e: Exception) {
            return respuesta(502, "{\"error\":${comillas(e.message ?: "error")}}")
        }
        return respuesta(200, body)
    }

    private fun comillas(s: String): String =
        "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun respuesta(code: Int, body: String): WebResourceResponse {
        val cabeceras = HashMap<String, String>()
        cabeceras["Cache-Control"] = "no-store"
        cabeceras["Access-Control-Allow-Origin"] = "*"
        return WebResourceResponse(
            "application/json",
            "utf-8",
            code,
            if (code == 200) "OK" else "Error",
            cabeceras,
            ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
        )
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
