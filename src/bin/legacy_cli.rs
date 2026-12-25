use serde::Deserialize;
use serde_json::{json, Value};
use std::collections::HashMap;
use std::io::{self, Write};

#[derive(Deserialize)]
struct Config {
    providers: HashMap<String, Provider>,
}

#[derive(Deserialize)]
struct Provider {
    url: String,
    models: Vec<String>,
    key_env: String,
}

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    println!("\n=== AI-TERMINAL 1.0 ===\n");

    let yaml = std::fs::read_to_string("ai-terminal.yaml")?;
    let config: Config = serde_yaml::from_str(&yaml)?;

    let mut names: Vec<String> = config.providers.keys().cloned().collect();
    names.sort();

    for (i, name) in names.iter().enumerate() {
        println!("{} - {}", i + 1, name);
    }

    print!("\nEscolha o provedor: ");
    io::stdout().flush()?;

    let mut choice = String::new();
    io::stdin().read_line(&mut choice)?;
    let index: usize = choice.trim().parse()?;

    let name = names
        .get(index.checked_sub(1).ok_or("Opção inválida")?)
        .ok_or("Provedor inválido")?;

    let provider = config
        .providers
        .get(name)
        .ok_or("Provedor não encontrado")?;

    for (i, model) in provider.models.iter().enumerate() {
        println!("{} - {}", i + 1, model);
    }

    print!("\nEscolha o modelo: ");
    io::stdout().flush()?;

    let mut choice = String::new();
    io::stdin().read_line(&mut choice)?;
    let index: usize = choice.trim().parse()?;

    let model = provider
        .models
        .get(index.checked_sub(1).ok_or("Modelo inválido")?)
        .ok_or("Modelo não encontrado")?;

    let api_key = rpassword::prompt_password("Cole sua chave API: ")?;

    if api_key.trim().is_empty() {
        return Err("Chave vazia".into());
    }

    let client = reqwest::Client::new();
    let mut messages: Vec<Value> = Vec::new();

    println!("\nConectado! Digite /sair para encerrar.\n");

    loop {
        print!("Você: ");
        io::stdout().flush()?;

        let mut input = String::new();
        io::stdin().read_line(&mut input)?;
        let input = input.trim();

        if input == "/sair" || input == "/exit" {
            break;
        }

        if input == "/clear" {
            messages.clear();
            println!("Histórico limpo.");
            continue;
        }

        if input.is_empty() {
            continue;
        }

        messages.push(json!({
            "role": "user",
            "content": input
        }));

        let response = client
            .post(&provider.url)
            .bearer_auth(api_key.trim())
            .json(&json!({
                "model": model,
                "messages": messages,
                "temperature": 0.7,
                "max_tokens": 1024
            }))
            .send()
            .await?;

        let status = response.status();
        let result: Value = response.json().await?;

        if !status.is_success() {
            println!("Erro HTTP {}: {}", status, result);
            messages.pop();
            continue;
        }

        let answer = result["choices"][0]["message"]["content"]
            .as_str()
            .unwrap_or("Resposta não encontrada")
            .to_string();

        println!("\nIA: {}\n", answer);

        messages.push(json!({
            "role": "assistant",
            "content": answer
        }));
    }

    Ok(())
}
