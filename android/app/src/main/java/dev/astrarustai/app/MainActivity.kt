package dev.astrarustai.app

import android.os.Bundle
import android.app.ActivityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import kotlin.math.roundToInt

private val Navy = Color(0xFF101B35)
private val Panel = Color(0xFF172544)
private val Blue = Color(0xFF3478F6)
private val TextMain = Color(0xFFF3F6FF)
private val TextMuted = Color(0xFFAAB8D2)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val memoryInfo = ActivityManager.MemoryInfo()
        (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memoryInfo)
        val totalRamGb = (memoryInfo.totalMem / (1024.0 * 1024.0 * 1024.0)).roundToInt().coerceAtLeast(2)
        setContent { AstraApp(totalRamGb) }
    }
}

@Composable
private fun AstraApp(totalRamGb: Int) {
    var page by remember { mutableStateOf("Início") }
    var mode by remember { mutableStateOf("Assistido") }
    var ramText by remember { mutableStateOf(totalRamGb.toString()) }
    var modelPath by remember { mutableStateOf("\$HOME/models/model.gguf") }
    var serverPort by remember { mutableStateOf("8080") }
    var provider by remember { mutableStateOf("NVIDIA NIM") }
    var modelName by remember { mutableStateOf("nvidia/nemotron-3.5-decision-8b") }
    var showModes by remember { mutableStateOf(false) }
    var showProviders by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    val ram = ramText.toIntOrNull()?.coerceIn(2, 32) ?: 4
    val localProfile = when {
        ram <= 4 -> LocalProfile("Leve", "0.5B–1B", "Q4_K_M", "1024", "2", "Perfil conservador para aparelhos com 4 GB. Prefira um modelo pequeno e feche apps pesados.")
        ram <= 6 -> LocalProfile("Equilibrado", "1B–2B", "Q4_K_M", "2048", "3", "Modelo pequeno/médio, com contexto moderado.")
        ram <= 8 -> LocalProfile("Ampliado", "2B–3B", "Q4_K_M", "2048", "4", "Use modelos compactos; monitore a memória livre.")
        else -> LocalProfile("Maior memória", "3B–7B", "Q4_K_M", "4096", "4", "O limite real depende da RAM livre, do Android e do tamanho do arquivo GGUF.")
    }
    val safePort = serverPort.toIntOrNull()?.takeIf { it in 1024..65535 } ?: 8080
    val localCommand = "cd ~/llama.cpp/build/bin && ./llama-server -m \"$modelPath\" --host 127.0.0.1 --port $safePort --alias local-model -c ${localProfile.context} -t ${localProfile.threads}"
    val setupCommand = """pkg update -y && pkg install -y git cmake clang libandroid-spawn && \
git clone https://github.com/ggml-org/llama.cpp ~/llama.cpp && \
cd ~/llama.cpp && cmake -B build -DCMAKE_BUILD_TYPE=Release -DGGML_OPENMP=OFF && \
cmake --build build --config Release --parallel 2"""
    val downloadHint = """mkdir -p ~/models
# Coloque um arquivo GGUF pequeno dentro de ~/models e ajuste o caminho na página Local."""

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Blue, background = Navy, surface = Panel,
        onPrimary = Color.White, onBackground = TextMain, onSurface = TextMain
    )) {
        Column(Modifier.fillMaxSize().background(Navy).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("SUPER HUB", color = TextMain, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text("AI ASSISTANT  •  ANDROID", color = TextMuted, fontSize = 11.sp, letterSpacing = 2.sp)
                }
                Text("Rust Core", color = Blue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Início", "Local", "NVIDIA").forEach { item ->
                    FilterChip(
                        selected = page == item,
                        onClick = { page = item },
                        label = { Text(item) }
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            when (page) {
                "Local" -> LocalPage(
                    ramText = ramText,
                    totalRamGb = totalRamGb,
                    onRamChange = { ramText = it.filter(Char::isDigit).take(2) },
                    profile = localProfile,
                    modelPath = modelPath,
                    onModelPathChange = { modelPath = it },
                    port = serverPort,
                    onPortChange = { serverPort = it.filter(Char::isDigit).take(5) },
                    setupCommand = setupCommand,
                    downloadHint = downloadHint,
                    runCommand = localCommand,
                    onCopy = { text -> clipboard.setText(AnnotatedString(text)); copied = true },
                    copied = copied
                )
                "NVIDIA" -> NvidiaPage(
                    modelName = modelName,
                    onModelChange = { modelName = it }
                )
                else -> HomePage(
                    mode = mode,
                    showModes = showModes,
                    onModeMenu = { showModes = true },
                    onModeDismiss = { showModes = false },
                    onModeSelect = { mode = it; showModes = false },
                    provider = provider,
                    onLocal = { page = "Local" },
                    onNvidia = { page = "NVIDIA" }
                )
            }
            Spacer(Modifier.height(8.dp))
            Text("Super Hub • Núcleo Rust em integração • Interface Android", color = TextMuted, fontSize = 10.sp)
        }
        if (showProviders) {
            AlertDialog(
                onDismissRequest = { showProviders = false },
                title = { Text("Provedor") },
                text = { Text("Selecione onde o modelo será executado.") },
                confirmButton = {
                    TextButton(onClick = { provider = "NVIDIA NIM"; page = "NVIDIA"; showProviders = false }) { Text("NVIDIA NIM") }
                },
                dismissButton = {
                    TextButton(onClick = { provider = "llama.cpp local"; page = "Local"; showProviders = false }) { Text("Local") }
                }
            )
        }
    }
}

private data class LocalProfile(
    val label: String, val modelRange: String, val quant: String,
    val context: String, val threads: String, val note: String
)

@Composable
private fun HomePage(
    mode: String, showModes: Boolean, onModeMenu: () -> Unit,
    onModeDismiss: () -> Unit, onModeSelect: (String) -> Unit,
    provider: String,
    onLocal: () -> Unit, onNvidia: () -> Unit
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CardBlock {
            Text("Seu assistente", color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Escolha onde a IA vai rodar. A página Local mostra os comandos para preparar e iniciar o servidor.", color = TextMuted)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Modo: $mode", color = TextMain, modifier = Modifier.weight(1f))
                Box {
                    OutlinedButton(onClick = onModeMenu) { Text("Alterar") }
                    DropdownMenu(expanded = showModes, onDismissRequest = onModeDismiss) {
                        listOf("Manual", "Assistido", "Autônomo").forEach {
                            DropdownMenuItem(text = { Text(it) }, onClick = { onModeSelect(it) })
                        }
                    }
                }
            }
        }
        CardBlock {
            Text("Provedor atual", color = TextMuted)
            Text(provider, color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onNvidia, modifier = Modifier.weight(1f)) { Text("Configurar NVIDIA") }
                OutlinedButton(onClick = onLocal, modifier = Modifier.weight(1f)) { Text("Configurar local") }
            }
        }
        Text("O Rust é o núcleo de lógica e comunicação. A tela Android é a interface; a ponte JNI ainda será conectada antes de o chat funcionar de ponta a ponta.", color = TextMuted, fontSize = 12.sp)
    }
}

@Composable
private fun LocalPage(
    ramText: String, totalRamGb: Int, onRamChange: (String) -> Unit, profile: LocalProfile,
    modelPath: String, onModelPathChange: (String) -> Unit,
    port: String, onPortChange: (String) -> Unit,
    setupCommand: String, downloadHint: String, runCommand: String,
    onCopy: (String) -> Unit, copied: Boolean
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CardBlock {
            Text("IA local • llama.cpp", color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Esta página mostra os comandos para compilar e iniciar o servidor local no Termux. Ela não executa comandos automaticamente.", color = TextMuted)
            OutlinedTextField(
                value = ramText, onValueChange = onRamChange, label = { Text("RAM total do aparelho (GB)") },
                supportingText = { Text("RAM detectada: $totalRamGb GB. Você pode ajustar este valor se necessário.") },
                singleLine = true, modifier = Modifier.fillMaxWidth()
            )
        }
        CardBlock {
            Text("Perfil sugerido: ${profile.label}", color = Blue, fontWeight = FontWeight.Bold)
            Text("Modelos: ${profile.modelRange} • Quantização: ${profile.quant}", color = TextMain)
            Text("Contexto: ${profile.context} tokens • Threads: ${profile.threads}", color = TextMain)
            Text(profile.note, color = TextMuted, fontSize = 12.sp)
            Text("A RAM livre pode ser menor que a RAM total. Se o Android fechar o servidor, reduza o tamanho do modelo ou o contexto.", color = TextMuted, fontSize = 12.sp)
        }
        CardBlock {
            Text("1. Preparar o Termux e compilar", color = TextMain, fontWeight = FontWeight.Bold)
            CodePanel(setupCommand, onCopy)
            if (copied) Text("Comando copiado.", color = Blue, fontSize = 12.sp)
            Text("A compilação pode demorar e ocupar bastante armazenamento. Não é executada por esta página.", color = TextMuted, fontSize = 12.sp)
        }
        CardBlock {
            Text("2. Preparar o modelo GGUF", color = TextMain, fontWeight = FontWeight.Bold)
            Text(downloadHint, color = TextMuted, fontSize = 12.sp)
            OutlinedTextField(value = modelPath, onValueChange = onModelPathChange, label = { Text("Caminho do arquivo .gguf") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Text("Use apenas um modelo compatível com llama.cpp e pequeno o suficiente para a memória disponível.", color = TextMuted, fontSize = 12.sp)
        }
        CardBlock {
            Text("3. Iniciar o servidor local", color = TextMain, fontWeight = FontWeight.Bold)
            OutlinedTextField(value = port, onValueChange = onPortChange, label = { Text("Porta local") }, singleLine = true)
            CodePanel(runCommand, onCopy)
            if (copied) Text("Comando copiado.", color = Blue, fontSize = 12.sp)
            Text("Endereço para o Astra: http://127.0.0.1:${port.toIntOrNull()?.takeIf { it in 1024..65535 } ?: 8080}/v1/chat/completions", color = TextMuted, fontSize = 12.sp)
        }
        Text("Importante: o endereço 127.0.0.1 só funciona quando o servidor está no mesmo aparelho que o app. O modo local não usa a API da NVIDIA.", color = TextMuted, fontSize = 12.sp)
    }
}

@Composable
private fun NvidiaPage(
    modelName: String, onModelChange: (String) -> Unit
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CardBlock {
            Text("NVIDIA NIM", color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Provedor em nuvem. Requer internet e uma chave API guardada com segurança no Android Keystore quando a integração for concluída.", color = TextMuted)
            Text("Endpoint: https://integrate.api.nvidia.com/v1/chat/completions", color = TextMain, fontSize = 12.sp)
            Text("Modelo selecionado", color = TextMuted)
            OutlinedTextField(value = modelName, onValueChange = onModelChange, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Text("A chave não deve ser digitada nesta tela de protótipo nem salva no YAML.", color = TextMuted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun CardBlock(content: @Composable ColumnScope.() -> Unit) {
    Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun CodePanel(command: String, onCopy: (String) -> Unit) {
    Surface(color = Navy, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(command, color = TextMain, fontSize = 11.sp, lineHeight = 16.sp, maxLines = 12, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = { onCopy(command) }, modifier = Modifier.align(Alignment.End)) { Text("Copiar comandos") }
        }
    }
}
