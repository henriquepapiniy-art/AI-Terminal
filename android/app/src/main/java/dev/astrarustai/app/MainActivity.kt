package dev.astrarustai.app

import android.app.ActivityManager
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Navy = Color(0xFF0B1220)
private val Panel = Color(0xFF151F32)
private val Blue = Color(0xFF3478F6)
private val MainText = Color(0xFFF3F6FF)
private val Muted = Color(0xFFAAB8D2)
private const val PREFS = "super_hub"
private const val KEY_ALIAS = "super_hub_api_key_v1"
private const val DEFAULT_ENDPOINT = "https://integrate.api.nvidia.com/v1/chat/completions"
private const val DEFAULT_MODEL = "meta/llama-3.1-8b-instruct"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val info = ActivityManager.MemoryInfo()
        (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        val ramGb = (info.totalMem / (1024.0 * 1024.0 * 1024.0)).toInt().coerceAtLeast(1)
        setContent { SuperHubApp(filesDir, ramGb) }
    }
}

private data class Message(val role: String, val content: String)
private data class Project(val name: String, val updated: Long, val preview: String)

@Composable
private fun SuperHubApp(filesDir: File, ramGb: Int) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, 0) }
    var page by remember { mutableStateOf("Chat") }
    var endpoint by remember { mutableStateOf(prefs.getString("endpoint", DEFAULT_ENDPOINT) ?: DEFAULT_ENDPOINT) }
    var model by remember { mutableStateOf(prefs.getString("model", DEFAULT_MODEL) ?: DEFAULT_MODEL) }
    var apiKey by remember { mutableStateOf(SecretStore.read(context)) }
    var draftKey by remember { mutableStateOf(apiKey) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Agente pronto • núcleo Rust carregado") }
    var projectName by remember { mutableStateOf("") }
    var projectNote by remember { mutableStateOf("") }
    var projects by remember { mutableStateOf(loadProjects(filesDir)) }
    var messages by remember { mutableStateOf(loadMessages(prefs)) }
    val scope = rememberCoroutineScope()

    MaterialTheme(colorScheme = darkColorScheme(primary = Blue, background = Navy, surface = Panel, onBackground = MainText, onSurface = MainText)) {
        Column(Modifier.fillMaxSize().background(Navy).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("SUPER HUB", color = MainText, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                    Text("AGENTE ANDROID • RUST CORE", color = Muted, fontSize = 10.sp, letterSpacing = 1.5.sp)
                }
                Surface(color = Panel, shape = RoundedCornerShape(50)) { Text("${ramGb} GB RAM", color = Blue, modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp), fontSize = 11.sp) }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf("Chat", "Projetos", "Configurar").forEach { tab ->
                    FilterChip(selected = page == tab, onClick = { page = tab }, label = { Text(tab) })
                }
            }
            Spacer(Modifier.height(10.dp))
            when (page) {
                "Projetos" -> ProjectsPage(projects, projectName, { projectName = it }, projectNote, { projectNote = it }, {
                    val name = projectName.trim()
                    if (name.isNotEmpty()) {
                        val file = saveProject(filesDir, name, projectNote)
                        projects = loadProjects(filesDir)
                        projectName = ""; projectNote = ""
                        status = "Projeto salvo localmente: ${file.name}"
                    }
                }, { selected ->
                    val content = readProject(filesDir, selected)
                    messages = messages + Message("assistant", "Projeto '$selected' aberto no espaço interno.\n\n$content")
                    saveMessages(prefs, messages); page = "Chat"
                })
                "Configurar" -> SettingsPage(endpoint, { endpoint = it }, model, { model = it }, draftKey, { draftKey = it }, {
                    prefs.edit().putString("endpoint", endpoint.trim()).putString("model", model.trim()).apply()
                    SecretStore.write(context, draftKey)
                    apiKey = draftKey
                    status = "Configurações salvas. A chave fica protegida pelo Android Keystore."
                })
                else -> ChatPage(messages, input, { input = it }, busy, status, apiKey.isNotBlank(), { prompt ->
                    if (busy || prompt.isBlank()) return@ChatPage
                    input = ""
                    val userMessage = Message("user", prompt.trim())
                    val updated = messages + userMessage
                    messages = updated
                    saveMessages(prefs, updated)
                    val toolReply = runInternalTool(filesDir, prompt, ramGb)
                    if (toolReply != null) {
                        messages = messages + Message("assistant", toolReply)
                        saveMessages(prefs, messages)
                        status = "Ferramenta interna executada"
                    } else if (apiKey.isBlank()) {
                        messages = messages + Message("assistant", "Para conversar com o modelo, abra Configurar e adicione sua chave de API. As ferramentas locais continuam disponíveis sem chave.\n\nComandos internos: /device, /projects, /new-project Nome do projeto")
                        saveMessages(prefs, messages)
                    } else {
                        busy = true; status = "Agente pensando…"
                        scope.launch {
                            val answer = withContext(Dispatchers.IO) {
                                try {
                                    val history = (updated.takeLast(24).map { JSONObject().put("role", it.role).put("content", it.content) })
                                    val system = JSONObject().put("role", "system").put("content", "Você é o Super Hub, um agente Android integrado. Responda em português. Ajude a planejar e desenvolver projetos. Você tem ferramentas internas locais para /device, /projects e /new-project Nome. Nunca diga que executou uma ação que não ocorreu. Peça confirmação antes de ações destrutivas, compras, envio externo ou mudanças importantes. Não solicite segredos no chat.")
                                    val payload = JSONArray().put(system)
                                    history.forEach { payload.put(it) }
                                    RustBridge.nativeChat(endpoint.trim(), model.trim(), apiKey, payload.toString())
                                } catch (e: Exception) { "ERRO: ${e.message ?: "Falha ao chamar o núcleo Rust"}" }
                            }
                            messages = messages + Message("assistant", answer)
                            saveMessages(prefs, messages)
                            status = if (answer.startsWith("ERRO:")) "Falha na solicitação" else "Resposta recebida pelo núcleo Rust"
                            busy = false
                        }
                    }
                }, { messages = emptyList(); saveMessages(prefs, emptyList()); status = "Nova conversa iniciada" })
            }
            Spacer(Modifier.height(8.dp))
            Text(status, color = Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun ChatPage(messages: List<Message>, input: String, onInput: (String) -> Unit, busy: Boolean, status: String, hasKey: Boolean, onSend: (String) -> Unit, onClear: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Conversa com o agente", color = MainText, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(if (hasKey) "Provedor configurado" else "Modo ferramentas locais • configure uma API para chat", color = Muted, fontSize = 11.sp)
            }
            TextButton(onClick = onClear) { Text("Nova conversa") }
        }
        Spacer(Modifier.height(8.dp))
        if (messages.isEmpty()) {
            HubCard {
                Text("O que vamos construir hoje?", color = MainText, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text("O Super Hub reúne conversa, ferramentas locais e seus projetos no mesmo aplicativo.", color = Muted)
                Text("Experimente: /device  •  /projects  •  /new-project Meu app", color = Blue, fontSize = 12.sp)
            }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages) { msg ->
                val user = msg.role == "user"
                Surface(color = if (user) Color(0xFF203B68) else Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(if (user) "VOCÊ" else "SUPER HUB", color = if (user) Color(0xFF9FC2FF) else Blue, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(msg.content, color = MainText, fontSize = 14.sp)
                    }
                }
            }
            if (busy) item { Text("O núcleo Rust está processando…", color = Blue, fontSize = 12.sp) }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            OutlinedTextField(value = input, onValueChange = onInput, modifier = Modifier.weight(1f), placeholder = { Text("Escreva para o agente…") }, maxLines = 4)
            Button(onClick = { onSend(input) }, enabled = input.isNotBlank() && !busy, modifier = Modifier.height(54.dp)) { Text("Enviar") }
        }
    }
}

@Composable
private fun ProjectsPage(projects: List<Project>, name: String, onName: (String) -> Unit, note: String, onNote: (String) -> Unit, onSave: () -> Unit, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Espaço de projetos", color = MainText, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        HubCard {
            OutlinedTextField(name, onName, modifier = Modifier.fillMaxWidth(), label = { Text("Nome do projeto") }, singleLine = true)
            OutlinedTextField(note, onNote, modifier = Modifier.fillMaxWidth(), label = { Text("Descrição / notas") }, minLines = 3)
            Button(onClick = onSave, enabled = name.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Criar projeto no Super Hub") }
            Text("Os arquivos ficam no armazenamento privado do aplicativo.", color = Muted, fontSize = 11.sp)
        }
        Text("Seus projetos", color = MainText, fontWeight = FontWeight.SemiBold)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            items(projects) { project ->
                HubCard {
                    Text(project.name, color = MainText, fontWeight = FontWeight.Bold)
                    Text(project.preview, color = Muted, fontSize = 12.sp, maxLines = 2)
                    TextButton(onClick = { onOpen(project.name) }) { Text("Abrir no chat") }
                }
            }
        }
    }
}

@Composable
private fun SettingsPage(endpoint: String, onEndpoint: (String) -> Unit, model: String, onModel: (String) -> Unit, key: String, onKey: (String) -> Unit, onSave: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Conexão do modelo", color = MainText, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        HubCard {
            Text("NVIDIA NIM / API compatível com OpenAI", color = Blue, fontWeight = FontWeight.Bold)
            OutlinedTextField(endpoint, onEndpoint, modifier = Modifier.fillMaxWidth(), label = { Text("Endpoint /v1/chat/completions") }, singleLine = true)
            OutlinedTextField(model, onModel, modifier = Modifier.fillMaxWidth(), label = { Text("Nome do modelo") }, singleLine = true)
            OutlinedTextField(key, onKey, modifier = Modifier.fillMaxWidth(), label = { Text("Chave API") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Button(onClick = onSave, modifier = Modifier.fillMaxWidth()) { Text("Salvar configuração") }
            Text("A chave é criptografada com uma chave AES guardada no Android Keystore. Ela não é incluída no histórico nem enviada ao GitHub.", color = Muted, fontSize = 11.sp)
        }
        HubCard {
            Text("Modo local", color = MainText, fontWeight = FontWeight.Bold)
            Text("O núcleo Rust já está dentro do APK. O mecanismo de modelo totalmente offline e o runtime GGUF embarcado são etapas separadas; esta versão não finge executar um modelo local sem ele.", color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun HubCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(color = Panel, shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

private object SecretStore {
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }
    fun write(context: android.content.Context, value: String) {
        val prefs = context.getSharedPreferences(PREFS, 0)
        if (value.isBlank()) { prefs.edit().remove("secret").apply(); return }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val combined = cipher.iv + encrypted
        prefs.edit().putString("secret", Base64.encodeToString(combined, Base64.NO_WRAP)).apply()
    }
    fun read(context: android.content.Context): String {
        return try {
            val encoded = context.getSharedPreferences(PREFS, 0).getString("secret", null) ?: return ""
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            val iv = bytes.copyOfRange(0, 12)
            val encrypted = bytes.copyOfRange(12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (_: Exception) { "" }
    }
}

private fun loadMessages(prefs: android.content.SharedPreferences): List<Message> = try {
    val array = JSONArray(prefs.getString("messages", "[]"))
    (0 until array.length()).map { val item = array.getJSONObject(it); Message(item.getString("role"), item.getString("content")) }
} catch (_: Exception) { emptyList() }

private fun saveMessages(prefs: android.content.SharedPreferences, messages: List<Message>) {
    val array = JSONArray()
    messages.takeLast(80).forEach { array.put(JSONObject().put("role", it.role).put("content", it.content)) }
    prefs.edit().putString("messages", array.toString()).apply()
}

private fun safeProjectName(name: String) = name.trim().replace(Regex("[^A-Za-z0-9._ -]"), "_").replace(' ', '_').take(48).ifBlank { "projeto" }
private fun projectsDir(filesDir: File) = File(filesDir, "projects").apply { mkdirs() }
private fun saveProject(filesDir: File, name: String, note: String): File {
    val file = File(projectsDir(filesDir), "${safeProjectName(name)}.md")
    file.writeText("# $name\n\n$note\n\nAtualizado: ${System.currentTimeMillis()}\n")
    return file
}
private fun loadProjects(filesDir: File): List<Project> = projectsDir(filesDir).listFiles { f -> f.extension == "md" }?.map { f ->
    Project(f.nameWithoutExtension.replace('_', ' '), f.lastModified(), f.readText().lineSequence().drop(2).take(2).joinToString(" ").take(140))
}?.sortedByDescending { it.updated } ?: emptyList()
private fun readProject(filesDir: File, name: String) = File(projectsDir(filesDir), "${safeProjectName(name)}.md").takeIf { it.isFile }?.readText() ?: "Projeto não encontrado."

private fun runInternalTool(filesDir: File, prompt: String, ramGb: Int): String? {
    val command = prompt.trim()
    return when {
        command.equals("/device", true) -> "Informações do aparelho:\n• RAM total detectada: ${ramGb} GB\n• Plataforma: Android\n• Núcleo do agente: Rust integrado no APK\n• Armazenamento de projetos: privado do Super Hub"
        command.equals("/projects", true) -> {
            val names = loadProjects(filesDir).map { "• ${it.name}" }
            if (names.isEmpty()) "Ainda não há projetos. Use /new-project Nome para criar o primeiro." else "Projetos salvos:\n${names.joinToString("\n")}"
        }
        command.startsWith("/new-project ", true) -> {
            val name = command.substringAfter(' ').trim()
            if (name.isBlank()) "Informe um nome: /new-project Meu projeto" else {
                saveProject(filesDir, name, "Projeto criado pelo agente Super Hub.")
                "Projeto '$name' criado no espaço interno do aplicativo. Abra a aba Projetos para adicionar detalhes."
            }
        }
        else -> null
    }
}
