use ai_terminal_core::{MemoryStore, RouterConfig, TaskKind, route};
use reqwest::Client;
use serde_json::{Value, json};
use std::{
    env, fs,
    io::{self, Write},
    path::{Component, Path, PathBuf},
};

fn input(prompt: &str) -> io::Result<String> {
    print!("{prompt}");
    io::stdout().flush()?;
    let mut s = String::new();
    io::stdin().read_line(&mut s)?;
    Ok(s.trim_end().to_string())
}

fn workspace() -> io::Result<PathBuf> {
    let p = PathBuf::from("workspace");
    fs::create_dir_all(&p)?;
    p.canonicalize()
}

fn safe_target(root: &Path, rel: &str, must_exist: bool) -> io::Result<PathBuf> {
    let p = Path::new(rel);
    if p.as_os_str().is_empty()
        || p.is_absolute()
        || p.components().any(|c| !matches!(c, Component::Normal(_)))
    {
        return Err(io::Error::new(
            io::ErrorKind::InvalidInput,
            "Use um caminho relativo simples dentro de workspace/; '..' e caminhos absolutos não são permitidos.",
        ));
    }
    let joined = root.join(p);
    if must_exist {
        let real = joined.canonicalize()?;
        if !real.starts_with(root) || !real.is_file() {
            return Err(io::Error::new(
                io::ErrorKind::PermissionDenied,
                "O arquivo precisa estar dentro de workspace/.",
            ));
        }
        Ok(real)
    } else {
        let parent = joined
            .parent()
            .ok_or_else(|| io::Error::new(io::ErrorKind::InvalidInput, "Caminho inválido"))?;
        let real_parent = parent.canonicalize()?;
        if !real_parent.starts_with(root) {
            return Err(io::Error::new(
                io::ErrorKind::PermissionDenied,
                "A pasta precisa estar dentro de workspace/.",
            ));
        }
        if joined.exists() {
            let real = joined.canonicalize()?;
            if !real.starts_with(root) || !real.is_file() {
                return Err(io::Error::new(
                    io::ErrorKind::PermissionDenied,
                    "Destino não permitido.",
                ));
            }
            return Ok(real);
        }
        Ok(real_parent.join(joined.file_name().unwrap()))
    }
}

fn help() {
    println!(
        "\nComandos locais:\n  /help                 mostrar ajuda\n  /provider             mostrar provedor e endpoint ativos\n  /files                listar arquivos em workspace/\n  /read CAMINHO         ler arquivo de workspace/\n  /write CAMINHO        criar/substituir arquivo (pede confirmação)\n  /exit                 sair\n\nQualquer outra linha é enviada ao modelo configurado.\n"
    );
}

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    let provider = env::var("AI_TERMINAL_PROVIDER").unwrap_or_else(|_| "api".into());
    let provider = provider.to_ascii_lowercase();
    if provider != "api" && provider != "local" {
        eprintln!("AI_TERMINAL_PROVIDER deve ser 'api' ou 'local'.");
        return Ok(());
    }
    let decision = route(
        TaskKind::General,
        RouterConfig {
            local_available: provider == "local",
            cloud_available: provider == "api",
            prefer_local: provider == "local",
        },
    )?;
    let key = env::var("AI_TERMINAL_API_KEY").unwrap_or_default();
    let model = env::var("AI_TERMINAL_MODEL").unwrap_or_default();
    let default_base = if provider == "local" {
        "http://127.0.0.1:11434/v1"
    } else {
        "https://api.openai.com/v1"
    };
    let base = env::var("AI_TERMINAL_BASE_URL").unwrap_or_else(|_| default_base.into());
    if model.is_empty() || (provider == "api" && key.is_empty()) {
        eprintln!("Configuração incompleta para o provedor '{provider}'.");
        if provider == "local" {
            eprintln!(
                "Defina AI_TERMINAL_MODEL. Exemplo: export AI_TERMINAL_MODEL='llama3.2'\nO servidor local deve estar ativo em {base} (padrão: Ollama). Não é necessária chave de API."
            );
        } else {
            eprintln!(
                "Defina AI_TERMINAL_MODEL e AI_TERMINAL_API_KEY. Exemplo: export AI_TERMINAL_MODEL='SEU_MODELO'\nexport AI_TERMINAL_API_KEY='SUA_CHAVE'"
            );
        }
        return Ok(());
    }
    let endpoint = format!("{}/chat/completions", base.trim_end_matches('/'));
    let client = Client::new();
    let root = workspace()?;
    let data_dir = env::var_os("AI_TERMINAL_DATA_DIR")
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from(env::var_os("HOME").unwrap_or_default()).join(".local/share/ai-terminal"));
    fs::create_dir_all(&data_dir)?;
    let memory = MemoryStore::open(data_dir.join("memory.sqlite3"))?;
    let mut history: Vec<Value> = vec![
        json!({"role":"system","content":"Você é o AI-Terminal, um assistente técnico objetivo. Explique comandos antes de sugerir seu uso. Você não executa comandos nem altera arquivos por conta própria; o usuário controla as ações locais pelos comandos explícitos do aplicativo."}),
    ];
    for message in memory.recent("default", 24)? {
        if ["user", "assistant"].contains(&message.role.as_str()) {
            history.push(json!({"role": message.role, "content": message.content}));
        }
    }
    println!("AI-Terminal 0.1.0 | workspace: {}", root.display());
    println!("Roteador: {:?} ({})", decision.provider, decision.reason);\n    println!("Memória local: {}", data_dir.join("memory.sqlite3").display());\n    println!("Provedor: {provider} | Modelo: {model} | Endpoint: {base}");
    println!("Digite /help para comandos.\n");
    loop {
        let line = input("você> ")?;
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        if trimmed == "/exit" {
            break;
        }
        if trimmed == "/help" {
            help();
            continue;
        }
        if trimmed == "/provider" {
            println!("Provedor: {provider} | Modelo: {model} | Endpoint: {base}");
            println!(
                "Autenticação: {}",
                if key.is_empty() {
                    "sem chave (modo local)"
                } else {
                    "chave configurada"
                }
            );
            continue;
        }
        if trimmed == "/files" {
            for entry in fs::read_dir(&root)? {
                let e = entry?;
                println!(
                    "{}{}",
                    e.file_name().to_string_lossy(),
                    if e.file_type()?.is_dir() { "/" } else { "" }
                );
            }
            continue;
        }
        if let Some(rel) = trimmed.strip_prefix("/read ") {
            match safe_target(&root, rel.trim(), true).and_then(fs::read_to_string) {
                Ok(content) => println!("\n{content}\n"),
                Err(e) => eprintln!("Não foi possível ler: {e}"),
            }
            continue;
        }
        if let Some(rel) = trimmed.strip_prefix("/write ") {
            let rel = rel.trim();
            match safe_target(&root, rel, false) {
                Ok(path) => {
                    let confirm = input(&format!(
                        "Confirma criar/substituir workspace/{rel}? [s/N] "
                    ))?;
                    if confirm.eq_ignore_ascii_case("s") || confirm.eq_ignore_ascii_case("sim") {
                        let content = input("Conteúdo (uma linha): ")?;
                        match fs::write(path, content) {
                            Ok(()) => println!("Arquivo salvo."),
                            Err(e) => eprintln!("Erro ao salvar: {e}"),
                        }
                    } else {
                        println!("Cancelado.");
                    }
                }
                Err(e) => eprintln!("Destino não permitido: {e}"),
            }
            continue;
        }
        if trimmed.starts_with('/') {
            println!("Comando desconhecido. Digite /help.");
            continue;
        }

        history.push(json!({"role":"user","content":line}));
        memory.save_message("default", "user", &line)?;\n        memory.save_message("default", "user", &line)?;
        let mut request = client
            .post(&endpoint)
            .json(&json!({"model":model,"messages":history,"temperature":0.4}));
        if !key.is_empty() {
            request = request.bearer_auth(&key);
        }
        let response = request.send().await;
        match response {
            Ok(resp) => {
                let status = resp.status();
                let body: Value = match resp.json().await {
                    Ok(v) => v,
                    Err(e) => {
                        eprintln!("Resposta inválida da API: {e}");
                        history.pop();
                        continue;
                    }
                };
                if !status.is_success() {
                    let msg = body
                        .pointer("/error/message")
                        .and_then(Value::as_str)
                        .unwrap_or("A API retornou um erro.");
                    eprintln!("Erro HTTP {status}: {msg}");
                    history.pop();
                    continue;
                }
                if let Some(answer) = body
                    .pointer("/choices/0/message/content")
                    .and_then(Value::as_str)
                {
                    println!("\nAI> {answer}\n");
                    history.push(json!({"role":"assistant","content":answer}));
                    memory.save_message("default", "assistant", answer)?;\n                    memory.save_message("default", "assistant", answer)?;
                    if history.len() > 25 {
                        history.drain(1..3);
                    }
                } else {
                    eprintln!("A API não retornou conteúdo de texto.");
                    history.pop();
                }
            }
            Err(e) => {
                eprintln!("Falha de conexão: {e}");
                history.pop();
            }
        }
    }
    println!("AI-Terminal encerrado.");
    Ok(())
}
