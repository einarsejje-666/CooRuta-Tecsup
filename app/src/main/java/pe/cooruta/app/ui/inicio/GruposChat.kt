package pe.cooruta.app.ui.inicio

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import pe.cooruta.app.data.Resultado
import pe.cooruta.app.data.repositorio.GrupoRepositorio
import pe.cooruta.app.data.repositorio.GrupoRepositorio.ChatGrupo
import pe.cooruta.app.data.repositorio.GrupoRepositorio.MensajeGrupo
import pe.cooruta.app.data.repositorio.MiRuta
import pe.cooruta.app.data.repositorio.RutasRepositorio
import pe.cooruta.app.ui.componentes.IconoAtras
import pe.cooruta.app.ui.componentes.IconoM
import pe.cooruta.app.ui.theme.Coo
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Grupos estilo WhatsApp: lista de chats (pestaña Grupos y «Mis grupos» de Perfil) y la pantalla de
 * cada grupo con su chat en tiempo real y las rutas compartidas con él. La información y la
 * administración del grupo siguen en DetalleGrupo (Grupos.kt), que se abre desde el encabezado.
 */

private val PALETA = listOf(
    Color(0xFF7189FF), Color(0xFF2BB673), Color(0xFFFF8A3D), Color(0xFFE356A3),
    Color(0xFF22B8CF), Color(0xFFB57BFF), Color(0xFFE5B83B), Color(0xFFFF6B6B)
)
private fun colorDe(clave: String) = PALETA[(clave.hashCode() and 0x7fffffff) % PALETA.size]
private val ES = Locale.forLanguageTag("es-PE")

/** Hasta qué momento leyó cada chat de grupo (se guarda en el teléfono, leído y escrito en segundo plano). */
internal object LecturaGrupos {
    /** null hasta terminar de leerlo del teléfono. */
    private val _leidos = MutableStateFlow<Map<String, Long>?>(null)
    val leidos: StateFlow<Map<String, Long>?> = _leidos
    @Volatile private var cargado = false

    suspend fun cargar(ctx: Context) {
        if (cargado) return
        cargado = true
        val guardados = withContext(Dispatchers.IO) { prefs(ctx).all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap() }
        _leidos.value = guardados + _leidos.value.orEmpty()
    }

    suspend fun marcar(ctx: Context, gid: String, ms: Long) {
        if ((_leidos.value?.get(gid) ?: 0L) >= ms) return
        _leidos.value = _leidos.value.orEmpty() + (gid to ms)
        withContext(Dispatchers.IO) { prefs(ctx).edit().putLong(gid, ms).apply() }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("grupos_leidos", Context.MODE_PRIVATE)
}

private fun sinLeer(c: ChatGrupo, leidos: Map<String, Long>?, yo: String?): Int {
    if (leidos == null) return 0
    val leido = leidos[c.grupo.id] ?: 0L
    return c.recientes.count { it.autorId != yo && (it.creadoMs ?: 0L) > leido }
}

/** Avisos de la pestaña: chats con mensajes nuevos, invitaciones y solicitudes por responder. */
@Composable
fun avisosGrupos(chats: Resultado<List<ChatGrupo>>?): Int {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { LecturaGrupos.cargar(ctx) }
    val leidos by LecturaGrupos.leidos.collectAsStateWithLifecycle()
    val yo = remember { GrupoRepositorio().miUid }
    return (chats as? Resultado.Exito<List<ChatGrupo>>)?.valor.orEmpty().sumOf { c ->
        (if (sinLeer(c, leidos, yo) > 0) 1 else 0) + (if (c.grupo.invitado) 1 else 0) + c.solicitudes
    }
}

/** Pestaña «Grupos». [chats]: null mientras carga; [alBuscar]: ir a Buscar (solo pasajeros). */
@Composable
fun GruposPestana(
    chats: Resultado<List<ChatGrupo>>?, alReintentar: () -> Unit, alAvisar: (String) -> Unit,
    alBuscar: (() -> Unit)?, modifier: Modifier = Modifier
) {
    Box(modifier) { ListaGrupos(chats, alReintentar, alAvisar, alBuscar) }
}

/** Error con botón para volver a intentar (lista, chat y rutas del grupo). */
@Composable
private fun ErrorConReintento(mensaje: String, alReintentar: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CirculoIcono(Icons.Rounded.CloudOff, 64.dp)
        Spacer(Modifier.height(14.dp))
        Text("Algo salió mal", color = Coo.Texto, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(mensaje, color = Coo.TextoTenue, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        BotonPrincipal("Reintentar", Icons.Rounded.Refresh) { alReintentar() }
    }
}

/** Lista de chats de grupo con el botón para crear uno; abre el chat o, si aún no entró, el detalle. */
@Composable
internal fun BoxScope.ListaGrupos(chats: Resultado<List<ChatGrupo>>?, alReintentar: () -> Unit, alAvisar: (String) -> Unit, alBuscar: (() -> Unit)?) {
    val repo = remember { GrupoRepositorio() }
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { LecturaGrupos.cargar(ctx) }
    val leidos by LecturaGrupos.leidos.collectAsStateWithLifecycle()
    var chat by rememberSaveable { mutableStateOf<String?>(null) }
    var detalle by rememberSaveable { mutableStateOf<String?>(null) }
    var creando by remember { mutableStateOf(false) }
    val yo = repo.miUid
    val lista = (chats as? Resultado.Exito<List<ChatGrupo>>)?.valor

    when {
        chats == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Coo.AzulBoton) }
        chats is Resultado.Error -> ErrorConReintento(chats.mensaje, alReintentar)
        lista.isNullOrEmpty() -> Column(
            Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CirculoIcono(Icons.Outlined.Group, 72.dp)
            Spacer(Modifier.height(16.dp))
            Text("Aún no estás en ningún grupo", color = Coo.Texto, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text("Crea uno con tus compañeros de viaje: chatean, comparten rutas y se organizan. También puedes unirte con el enlace que te compartan por WhatsApp.",
                color = Coo.TextoTenue, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            BotonPrincipal("Crear grupo", Icons.Rounded.GroupAdd) { creando = true }
        }
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)) {
            items(lista, key = { it.grupo.id }) { c ->
                FilaChat(c, sinLeer(c, leidos, yo), yo) {
                    if (c.grupo.activo) chat = c.grupo.id else detalle = c.grupo.id
                }
            }
        }
    }
    if (!lista.isNullOrEmpty()) BotonFlotante(Modifier.align(Alignment.BottomEnd).padding(20.dp)) { creando = true }

    if (creando) DialogoCrearGrupo(repo, alAvisar, alCerrar = { creando = false }, alCrear = { gid -> creando = false; detalle = gid })
    detalle?.let { gid -> DetalleGrupo(gid, repo, alAvisar, alCerrar = { detalle = null }) }
    chat?.let { gid ->
        PantallaChatGrupo(gid, repo, alAvisar, alBuscar = alBuscar?.let { b -> { chat = null; b() } }, alCerrar = { chat = null })
    }
}

@Composable
private fun FilaChat(c: ChatGrupo, nuevos: Int, yo: String?, alPulsar: () -> Unit) {
    val g = c.grupo
    val u = c.ultimo
    Row(
        Modifier.fillMaxWidth().clickable(onClick = alPulsar).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AvatarGrupo(g.nombre, g.id, 54.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(g.nombre, color = Coo.Texto, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (u != null) Text(horaLista(u.creadoMs), color = if (nuevos > 0) Coo.AzulUbicacion else Coo.TextoTenue,
                    fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (texto, destacado) = when {
                    g.invitado -> "Te invitaron · toca para responder" to true
                    g.pendiente -> "Esperando la aprobación del administrador" to false
                    c.solicitudes > 0 -> (if (c.solicitudes == 1) "1 solicitud para unirse" else "${c.solicitudes} solicitudes para unirse") to true
                    u != null -> (if (u.autorId == yo) "Tú: " else primerNombre(u.autorNombre) + ": ") + u.texto to false
                    else -> (if (g.miembros == 1) "1 integrante" else "${g.miembros} integrantes") + " · toca para escribir" to false
                }
                Text(texto, color = if (destacado) Coo.AzulUbicacion else Coo.TextoTenue, fontSize = 14.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (nuevos > 0) Contador(nuevos)
                else if (g.soyAdmin) Text("Admin", color = Coo.TextoTenue, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun Contador(n: Int) {
    Box(
        Modifier.padding(start = 8.dp).height(22.dp).widthIn(min = 22.dp).clip(RoundedCornerShape(50))
            .background(Coo.AzulBoton).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) { Text(if (n >= 30) "30+" else "$n", color = Coo.SobreBoton, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
}

/** Círculo con las iniciales del grupo y un color propio de ese grupo. */
@Composable
internal fun AvatarGrupo(nombre: String, clave: String, tamano: Dp) {
    val c = colorDe(clave)
    val iniciales = nombre.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.first().uppercase() }
    Box(
        Modifier.size(tamano).clip(CircleShape).background(Brush.linearGradient(listOf(c, c.copy(alpha = 0.6f)))),
        contentAlignment = Alignment.Center
    ) {
        if (iniciales.isEmpty()) IconoM(Icons.Outlined.Group, Color.White, tamano * 0.5f)
        else Text(iniciales, color = Color.White, fontSize = (tamano.value * 0.34f).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BotonFlotante(modifier: Modifier, alPulsar: () -> Unit) {
    val forma = RoundedCornerShape(18.dp)
    Box(
        modifier.size(58.dp).shadow(10.dp, forma).clip(forma)
            .background(Brush.linearGradient(listOf(Color(0xFF7189FF), Coo.AzulBoton, Color(0xFF3F55D9))))
            .clickable(onClick = alPulsar).semantics { contentDescription = "Crear grupo" },
        contentAlignment = Alignment.Center
    ) { IconoM(Icons.Rounded.GroupAdd, Coo.SobreBoton, 26.dp) }
}

private fun primerNombre(n: String) = nombrePropio(n.trim().substringBefore(' ')).ifBlank { "Alguien" }

private fun fechaDe(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())

/** "14:05", "Ayer" o "02/12/26", como la lista de chats de WhatsApp. */
private fun horaLista(ms: Long?): String {
    if (ms == null) return "Ahora"
    val f = fechaDe(ms)
    val hoy = LocalDate.now()
    return when (f.toLocalDate()) {
        hoy -> f.format(DateTimeFormatter.ofPattern("HH:mm"))
        hoy.minusDays(1) -> "Ayer"
        else -> f.format(DateTimeFormatter.ofPattern("dd/MM/yy"))
    }
}

/** Separador del chat: "Hoy", "Ayer" o "3 de diciembre". */
private fun dia(ms: Long?): String {
    if (ms == null) return "Hoy"
    val d = fechaDe(ms).toLocalDate()
    val hoy = LocalDate.now()
    return when (d) {
        hoy -> "Hoy"
        hoy.minusDays(1) -> "Ayer"
        else -> d.format(DateTimeFormatter.ofPattern(if (d.year == hoy.year) "d 'de' MMMM" else "d 'de' MMMM 'de' yyyy", ES))
    }
}

// ------------------------------------------------------------ pantalla del grupo

private sealed interface FilaMsg {
    val clave: String
    data class Dia(val texto: String) : FilaMsg { override val clave get() = "dia-$texto" }
    /** [autor]: nombre a mostrar sobre la burbuja (solo al cambiar de autor y si no es mío). */
    data class Msg(val m: MensajeGrupo, val autor: String?) : FilaMsg { override val clave get() = m.id }
}

private fun filasDe(ms: List<MensajeGrupo>, yo: String?): List<FilaMsg> = buildList {
    var diaActual: String? = null
    var anterior: String? = null
    ms.forEach { m ->
        val d = dia(m.creadoMs)
        if (d != diaActual) { add(FilaMsg.Dia(d)); diaActual = d; anterior = null }
        add(FilaMsg.Msg(m, if (m.autorId != yo && m.autorId != anterior) nombrePropio(m.autorNombre.ifBlank { "Integrante" }) else null))
        anterior = m.autorId
    }
}

@Composable
private fun PantallaChatGrupo(gid: String, repo: GrupoRepositorio, alAvisar: (String) -> Unit, alBuscar: (() -> Unit)?, alCerrar: () -> Unit) {
    val ctx = LocalContext.current
    val alcance = rememberCoroutineScope()
    val g by remember(gid) { repo.grupoEnVivo(gid) }.collectAsStateWithLifecycle(null)
    var intento by remember { mutableIntStateOf(0) }
    val estadoMensajes by remember(gid, intento) { repo.mensajesEnVivo(gid) }.collectAsStateWithLifecycle(null)
    val mensajes = (estadoMensajes as? Resultado.Exito<List<MensajeGrupo>>)?.valor.orEmpty()
    val integrantes by remember(gid) { repo.integrantesEnVivo(gid) }.collectAsStateWithLifecycle(emptyList())
    var pestana by rememberSaveable(gid) { mutableIntStateOf(0) }
    var texto by rememberSaveable(gid) { mutableStateOf("") }
    var enviando by remember { mutableStateOf(false) }
    var verInfo by remember { mutableStateOf(false) }
    var visto by remember { mutableStateOf(false) }
    val yo = repo.miUid
    val miNombre = integrantes.firstOrNull { it.uid == yo }?.nombre
    val filas = remember(mensajes, yo) { filasDe(mensajes, yo) }
    val lista = rememberLazyListState()

    // Con el chat abierto no llegan notificaciones de este grupo (ServicioMensajes lo comprueba).
    DisposableEffect(gid) {
        ChatAbierto.id = "grupo_$gid"
        onDispose { if (ChatAbierto.id == "grupo_$gid") ChatAbierto.id = null }
    }
    // Si salgo del grupo o me retiran, el chat se cierra.
    LaunchedEffect(g) { if (g != null) visto = true else if (visto) alCerrar() }
    // Lo que se ve queda leído; baja al último mensaje.
    LaunchedEffect(mensajes.size, pestana) {
        LecturaGrupos.marcar(ctx, gid, maxOf(System.currentTimeMillis(), mensajes.lastOrNull()?.creadoMs ?: 0L))
        if (pestana == 0 && filas.isNotEmpty()) lista.animateScrollToItem(filas.lastIndex)
    }

    Dialog(onDismissRequest = alCerrar, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Coo.Fondo).statusBarsPadding().navigationBarsPadding().imePadding()) {
            // ---------- encabezado: tocarlo abre la información del grupo ----------
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable(onClick = alCerrar).semantics { contentDescription = "Volver" },
                    contentAlignment = Alignment.Center
                ) { IconoAtras() }
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable { verInfo = true }.padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AvatarGrupo(g?.nombre.orEmpty(), gid, 42.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(g?.nombre ?: "Grupo", color = Coo.Texto, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        val nombres = integrantes.filter { !it.pendiente && !it.invitado }.sortedBy { it.uid != yo }
                            .joinToString(", ") { if (it.uid == yo) "Tú" else primerNombre(it.nombre) }
                        Text(nombres.ifBlank { "Toca para ver la información del grupo" }, color = Coo.TextoTenue, fontSize = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable { verInfo = true }.semantics { contentDescription = "Información del grupo" },
                    contentAlignment = Alignment.Center
                ) { IconoM(Icons.Outlined.Info, Coo.TextoTenue, 22.dp) }
            }
            // ---------- Chat | Rutas del grupo ----------
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(50))
                    .background(Coo.Campo).border(1.dp, Coo.Borde, RoundedCornerShape(50)).padding(4.dp)
            ) {
                listOf("Chat", "Rutas del grupo").forEachIndexed { i, t ->
                    val activa = pestana == i
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(50))
                            .background(if (activa) Coo.AzulBoton else Color.Transparent).clickable { pestana = i },
                        contentAlignment = Alignment.Center
                    ) { Text(t, color = if (activa) Coo.SobreBoton else Coo.TextoTenue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
            if (pestana == 0) {
                when (val e = estadoMensajes) {
                    null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Coo.AzulBoton)
                    }
                    is Resultado.Error -> Box(Modifier.weight(1f).fillMaxWidth()) { ErrorConReintento(e.mensaje) { intento++ } }
                    else -> LazyColumn(
                        Modifier.weight(1f).fillMaxWidth(), state = lista,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (filas.isEmpty()) item { ChatGrupoVacio() }
                        items(filas, key = { it.clave }) { f ->
                            when (f) {
                                is FilaMsg.Dia -> SeparadorDia(f.texto)
                                is FilaMsg.Msg -> BurbujaGrupo(f.m, f.m.autorId == yo, f.autor)
                            }
                        }
                    }
                }
                BarraEscribir(texto, { texto = it.take(1000) }, puede = texto.isNotBlank() && !enviando && miNombre != null) {
                    val t = texto
                    texto = ""
                    enviando = true
                    alcance.launch {
                        (repo.enviarMensaje(gid, t, miNombre.orEmpty()) as? Resultado.Error)?.let { alAvisar(it.mensaje) }
                        enviando = false
                    }
                }
            } else RutasDelGrupo(gid, alBuscar, Modifier.weight(1f).fillMaxWidth())
        }
    }
    if (verInfo) DetalleGrupo(gid, repo, alAvisar, alCerrar = { verInfo = false })
}

@Composable
private fun ChatGrupoVacio() {
    Column(Modifier.fillMaxWidth().padding(top = 48.dp, start = 24.dp, end = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CirculoIcono(Icons.Outlined.Group, 64.dp)
        Spacer(Modifier.height(12.dp))
        Text("Aún no hay mensajes", color = Coo.Texto, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text("Saluda al grupo y pónganse de acuerdo para viajar juntos. No compartas datos de pago ni tu dirección exacta.",
            color = Coo.TextoTenue, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SeparadorDia(texto: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(texto, color = Coo.TextoTenue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Coo.Campo).padding(horizontal = 12.dp, vertical = 5.dp))
    }
}

@Composable
private fun BurbujaGrupo(m: MensajeGrupo, mio: Boolean, autor: String?) {
    Box(
        Modifier.fillMaxWidth().padding(top = if (autor != null) 6.dp else 0.dp),
        contentAlignment = if (mio) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Column(
            Modifier.widthIn(max = 290.dp)
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (mio) 18.dp else 6.dp, bottomEnd = if (mio) 6.dp else 18.dp))
                .background(if (mio) Brush.linearGradient(listOf(Color(0xFF7189FF), Coo.AzulBoton)) else SolidColor(Coo.CampoActivo))
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            if (autor != null) Text(autor, color = colorDe(m.autorId), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(m.texto, color = if (mio) Coo.SobreBoton else Coo.Texto, fontSize = 15.sp, lineHeight = 20.sp)
            Text(
                if (m.enviando) "Enviando…" else m.creadoMs?.let { fechaDe(it).format(DateTimeFormatter.ofPattern("HH:mm")) }.orEmpty(),
                color = if (mio) Coo.SobreBoton.copy(alpha = 0.75f) else Coo.TextoTenue, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.End)
            )
        }
    }
}

@Composable
private fun BarraEscribir(texto: String, alCambiar: (String) -> Unit, puede: Boolean, alEnviar: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(18.dp)).background(Coo.Campo)
                .border(1.dp, Coo.Borde, RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (texto.isEmpty()) Text("Mensaje", color = Coo.TextoTenue, fontSize = 15.sp)
            BasicTextField(
                value = texto, onValueChange = alCambiar, maxLines = 5,
                textStyle = TextStyle(color = Coo.Texto, fontSize = 15.sp),
                cursorBrush = SolidColor(Coo.AzulUbicacion), modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.size(52.dp).clip(CircleShape)
                .background(if (puede) Brush.linearGradient(listOf(Color(0xFF7189FF), Coo.AzulBoton, Color(0xFF3F55D9))) else SolidColor(Coo.CampoActivo))
                .clickable(enabled = puede, onClick = alEnviar).semantics { contentDescription = "Enviar mensaje" },
            contentAlignment = Alignment.Center
        ) { IconoM(Icons.AutoMirrored.Rounded.Send, if (puede) Color.White else Coo.TextoTenue, 22.dp) }
    }
}

/** Rutas que los conductores compartieron solo con este grupo. */
@Composable
private fun RutasDelGrupo(gid: String, alBuscar: (() -> Unit)?, modifier: Modifier) {
    var intento by remember { mutableIntStateOf(0) }
    val estado by produceState<Resultado<List<MiRuta>>?>(null, gid, intento) {
        value = null
        value = RutasRepositorio().rutasDeMisGruposResultado().let { res ->
            if (res is Resultado.Exito) Resultado.Exito(res.valor.filter { gid in it.grupos }) else res
        }
    }
    val e = estado
    val r = (e as? Resultado.Exito<List<MiRuta>>)?.valor
    Box(modifier) {
        when {
            e == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Coo.AzulBoton) }
            e is Resultado.Error -> ErrorConReintento(e.mensaje) { intento++ }
            r.isNullOrEmpty() -> Column(
                Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Todavía no hay rutas del grupo", color = Coo.Texto, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Text("Cuando un conductor publique una ruta y elija compartirla con este grupo, aparecerá aquí.",
                    color = Coo.TextoTenue, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(r, key = { it.id }) { ruta -> TarjetaRutaGrupo(ruta, alBuscar) }
            }
        }
    }
}

@Composable
private fun TarjetaRutaGrupo(r: MiRuta, alBuscar: (() -> Unit)?) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Coo.Campo)
            .border(1.dp, Coo.BordeSuave, RoundedCornerShape(18.dp)).padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(null, r.nombre.ifBlank { "?" }, 36.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(nombrePropio(r.nombre.ifBlank { "Conductor" }), color = Coo.Texto, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val dias = if (r.dias.isEmpty()) "Todos los días" else r.dias.sorted().joinToString(" ") { "LMXJVSD"[it.value - 1].toString() }
                Text("Sale ${r.salida.format(DateTimeFormatter.ofPattern("HH:mm"))} · $dias", color = Coo.TextoTenue, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.fillMaxHeight().padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Coo.AzulBoton))
                Box(Modifier.width(2.dp).weight(1f).background(Coo.Borde))
                Box(Modifier.size(10.dp).clip(CircleShape).background(Coo.RojoDestino))
            }
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(r.origen, color = Coo.Texto, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(r.destino, color = Coo.Texto, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            when {
                !r.saleHoy -> "Hoy no sale"
                r.asientosLibres <= 0 -> "Hoy no tiene asientos libres"
                r.asientosLibres == 1 -> "Hoy: 1 asiento libre"
                else -> "Hoy: ${r.asientosLibres} asientos libres"
            },
            color = if (r.saleHoy && r.asientosLibres > 0) Coo.AzulUbicacion else Coo.TextoTenue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
        )
        if (alBuscar != null && r.saleHoy && r.asientosLibres > 0) {
            Spacer(Modifier.height(10.dp))
            BotonPrincipal("Pedir asiento en Buscar", Icons.Rounded.Search, Modifier.fillMaxWidth()) { alBuscar() }
        }
    }
}
