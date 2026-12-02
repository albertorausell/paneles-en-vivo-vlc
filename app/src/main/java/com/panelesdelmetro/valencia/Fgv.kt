package com.panelesdelmetro.valencia

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Cliente de la web de Metrovalencia (FGV). Hace el mismo trabajo que hacia el
 * backend Python: lee el auth_token de la pagina de horarios, hace el POST del
 * formulario y extrae las filas linea/destino/minutos del HTML que devuelve.
 *
 * Aqui NO hay CORS: es HTTP nativo del movil, por eso el APK no necesita servidor.
 */
object Fgv {

    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/145.0 Mobile Safari/537.36"
    private const val PAGE_URL = "https://www.metrovalencia.es/es/consulta-de-horarios-y-planificador/"
    private const val AJAX_URL =
        "https://www.metrovalencia.es/wp-content/themes/metrovalencia/functions/ajax-no-wp.php"

    private const val CACHE_TTL = 20_000L     // ms: reutiliza la respuesta de FGV
    private const val TOKEN_TTL = 3_600_000L  // ms: el token de la web dura

    private lateinit var client: OkHttpClient

    private var token: String? = null
    private var tokenEpoch = 0L

    private val cache = HashMap<String, Pair<Long, DatosEstacion>>()
    private val lock = Any()

    @Volatile private var init = false

    fun init(ctx: Context) {
        if (init) return
        synchronized(this) {
            if (init) return
            val tm = trustManager(ctx)
            val ssl = SSLContext.getInstance("TLS")
            ssl.init(null, arrayOf<TrustManager>(tm), null)
            client = OkHttpClient.Builder()
                .connectTimeout(25, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .sslSocketFactory(ssl.socketFactory, tm)
                .build()
            init = true
        }
    }

    /**
     * El servidor de FGV manda la cadena de certificados incompleta (le falta el
     * intermedio Sectigo). Los navegadores lo piden por AIA; OkHttp no. Solucion:
     * llevar ese intermedio dentro del APK y, si la validacion normal falla,
     * comprobar que la hoja esta firmada por el.
     */
    private fun trustManager(ctx: Context): X509TrustManager {
        val def = TrustManagerFactory
            .getInstance(TrustManagerFactory.getDefaultAlgorithm())
            .apply { init(null as KeyStore?) }
            .trustManagers
            .filterIsInstance<X509TrustManager>()
            .first()
        val extra: X509Certificate? = try {
            val cf = CertificateFactory.getInstance("X.509")
            ctx.assets.open("certs/sectigo-ov-r36.pem").use { cf.generateCertificate(it) as X509Certificate }
        } catch (e: Exception) {
            null
        }
        if (extra == null) return def
        return object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                def.checkClientTrusted(chain, authType)
            }
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                try { def.checkServerTrusted(chain, authType); return } catch (e: CertificateException) { }
                val c = chain ?: throw CertificateException("sin cadena")
                if (c.isEmpty()) throw CertificateException("cadena vacia")
                c[0].verify(extra.publicKey)
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = def.acceptedIssuers
        }
    }

    private fun http(url: String, body: String? = null): String {
        val b = Request.Builder().url(url).header("User-Agent", UA)
        if (body != null) {
            b.post(body.toRequestBody("application/x-www-form-urlencoded; charset=UTF-8".toMediaType()))
            b.header("X-Requested-With", "XMLHttpRequest")
            b.header("Referer", PAGE_URL)
        }
        client.newCall(b.build()).execute().use { r ->
            if (!r.isSuccessful) throw RuntimeException("HTTP ${r.code}")
            return r.body!!.string()
        }
    }

    private val TOKEN_RE = Pattern.compile("name=\"auth_token\"[^>]*value=\"([0-9a-f]{16,})\"")
    private val ACTION_RE = Pattern.compile("name=\"action\"[^>]*value=\"([^\"]+)\"")

    private fun tokenFor(page: String, action: String): String? {
        val m = TOKEN_RE.matcher(page)
        while (m.find()) {
            val fin = minOf(m.start() + 400, page.length)
            val seg = page.substring(m.start(), fin)
            val a = ACTION_RE.matcher(seg)
            if (a.find() && a.group(1) == action) return m.group(1)
        }
        return null
    }

    @Synchronized
    private fun getToken(force: Boolean = false): String {
        val now = System.currentTimeMillis()
        val t = token
        if (!force && t != null && now - tokenEpoch < TOKEN_TTL) return t
        val page = http(PAGE_URL)
        val tok = tokenFor(page, "horarios-estacion")
            ?: throw RuntimeException("no se encontro el auth_token en la web de FGV")
        token = tok
        tokenEpoch = now
        return tok
    }

    private val FILA_RE = Pattern.compile(
        "linea-(\\d+)[^>]*>.*?nombre-estacion\">([^<]+)</div>.*?minutos[^>]*>([^<]+)<",
        Pattern.DOTALL
    )

    private fun parseTrenes(htmlFrag: String): List<Tren> {
        val out = ArrayList<Tren>()
        val m = FILA_RE.matcher(htmlFrag)
        while (m.find()) {
            val linea = m.group(1) ?: continue
            val texto = m.group(3) ?: continue
            val num = Pattern.compile("(\\d+)").matcher(texto)
            if (!num.find()) continue   // "arribant" / sin minutos: se ignora
            val destino = htmlUnescape(percentDecode(m.group(2) ?: "").trim())
            out.add(Tren(linea = linea, destino = destino, minutos = num.group(1).toInt()))
        }
        out.sortWith(compareBy({ it.minutos }, { it.linea }, { it.destino }))
        return out
    }

    private val HORARIO_RE = Pattern.compile("class=\"hora\">(\\d+)</p>|class=\"minuto[^\"]*\">(\\d+)</p>")

    private fun parseHorario(htmlFrag: String): Map<String, List<Pair<Int, Int>>> {
        val out = HashMap<String, List<Pair<Int, Int>>>()
        val partes = htmlFrag.split("Trenes con destino")
        for (i in 1 until partes.size) {
            val parte = partes[i]
            val m = Pattern.compile("fw--600\">([^<]+)</span>").matcher(parte)
            if (!m.find()) continue
            val destino = (m.group(1) ?: "").trim()
            val pares = ArrayList<Pair<Int, Int>>()
            var hora: Int? = null
            val tag = HORARIO_RE.matcher(parte)
            while (tag.find()) {
                val g1 = tag.group(1)
                val g2 = tag.group(2)
                if (g1 != null) {
                    hora = g1.toInt()
                } else if (g2 != null && hora != null) {
                    pares.add(Pair(hora, g2.toInt()))
                }
            }
            if (pares.isNotEmpty()) out[destino] = pares
        }
        return out
    }

    private fun fetchEstacion(estacionId: String, dia: String): DatosEstacion {
        val inner = "auth_token=${getToken()}&action=horarios-estacion&estacion=$estacionId&dia=$dia"
        val body = "action=formularios_ajax&data=" + URLEncoder.encode(inner, "UTF-8")
        val raw = http(AJAX_URL, body)
        val payload = try {
            JSONObject(raw)
        } catch (e: Exception) {
            throw RuntimeException("respuesta no JSON de FGV: ${raw.take(200)}")
        }
        val htmlFrag = payload.optString("html", "")
        return DatosEstacion(parseTrenes(htmlFrag), parseHorario(htmlFrag))
    }

    /** Trenes + horario de una estacion, con cache corta (como el backend). */
    fun datosEstacion(estacionId: String, dia: String, force: Boolean): Pair<DatosEstacion, Long> {
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val c = cache[estacionId]
            if (c != null && !force && now - c.first < CACHE_TTL) return c.second to c.first
        }
        val datos = try {
            fetchEstacion(estacionId, dia)
        } catch (e: Exception) {
            // el token puede haberse caducado: se renueva una vez y se reintenta
            synchronized(lock) { token = null }
            fetchEstacion(estacionId, dia)
        }
        val ts = System.currentTimeMillis()
        synchronized(lock) { cache[estacionId] = ts to datos }
        return datos to ts
    }

    // ----- utilidades de texto -----

    /** unquote de Python: solo descodifica %XX, NO convierte '+' en espacio. */
    private fun percentDecode(s: String): String {
        if (s.indexOf('%') < 0) return s
        val out = StringBuilder(s.length)
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 3 <= s.length) {
                val hex = s.substring(i + 1, i + 3)
                try {
                    bytes.write(hex.toInt(16))
                    i += 3
                    continue
                } catch (e: NumberFormatException) { }
            }
            if (bytes.size() > 0) {
                out.append(String(bytes.toByteArray(), Charsets.UTF_8))
                bytes.reset()
            }
            out.append(c)
            i++
        }
        if (bytes.size() > 0) out.append(String(bytes.toByteArray(), Charsets.UTF_8))
        return out.toString()
    }

    private fun htmlUnescape(s: String): String = s
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
}

data class DatosEstacion(
    val trenes: List<Tren>,
    val horario: Map<String, List<Pair<Int, Int>>>
)

data class Tren(
    val linea: String,
    val destino: String,
    val minutos: Int,
    var hora: String? = null,
    var programado: Boolean = false
)
