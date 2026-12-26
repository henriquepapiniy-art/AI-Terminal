//! Astra Rust AI — núcleo compartilhado entre Android e ferramentas de desenvolvimento.
//! O chamador obtém credenciais de armazenamento seguro; este módulo nunca as persiste.

use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum AgentMode {
    Manual,
    Assisted,
    Autonomous,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ToolRisk {
    ReadOnly,
    Reversible,
    Destructive,
    ExternalSideEffect,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PermissionDecision {
    Allow,
    AskUser,
    Deny,
}

pub fn authorize_tool(
    mode: AgentMode,
    risk: ToolRisk,
    explicitly_allowed: bool,
) -> PermissionDecision {
    match mode {
        AgentMode::Manual => PermissionDecision::AskUser,
        AgentMode::Assisted => match risk {
            ToolRisk::ReadOnly if explicitly_allowed => PermissionDecision::Allow,
            _ => PermissionDecision::AskUser,
        },
        AgentMode::Autonomous => match risk {
            ToolRisk::ReadOnly | ToolRisk::Reversible if explicitly_allowed => {
                PermissionDecision::Allow
            }
            _ => PermissionDecision::AskUser,
        },
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ProviderConfig {
    pub id: String,
    pub display_name: String,
    pub base_url: String,
    pub models: Vec<String>,
    pub protocol: ApiProtocol,
    pub key_env: Option<String>,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ApiProtocol {
    OpenAiChatCompletions,
}

#[derive(Debug, Deserialize)]
pub struct AppConfig {
    pub app: Option<AppMetadata>,
    pub defaults: Option<AppDefaults>,
    pub providers: BTreeMap<String, ProviderFileEntry>,
}

#[derive(Debug, Deserialize)]
pub struct AppMetadata {
    pub id: Option<String>,
    pub name: Option<String>,
    pub language: Option<String>,
    pub version: Option<String>,
}

#[derive(Debug, Deserialize)]
pub struct AppDefaults {
    pub mode: Option<AgentMode>,
    pub temperature: Option<f32>,
    pub max_tokens: Option<u32>,
    pub provider: Option<String>,
}

#[derive(Debug, Deserialize)]
pub struct ProviderFileEntry {
    pub display_name: Option<String>,
    #[serde(alias = "base_url")]
    pub url: String,
    pub models: Vec<String>,
    pub key_env: Option<String>,
}

impl AppConfig {
    pub fn from_yaml(source: &str) -> Result<Self, serde_yaml::Error> {
        serde_yaml::from_str(source)
    }

    pub fn provider(&self, id: &str) -> Option<ProviderConfig> {
        let entry = self.providers.get(id)?;
        Some(ProviderConfig {
            id: id.to_owned(),
            display_name: entry.display_name.clone().unwrap_or_else(|| id.to_owned()),
            base_url: entry.url.clone(),
            models: entry.models.clone(),
            protocol: ApiProtocol::OpenAiChatCompletions,
            key_env: entry.key_env.clone(),
        })
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ChatMessage {
    pub role: String,
    pub content: String,
}

impl ChatMessage {
    pub fn user(content: impl Into<String>) -> Self {
        Self {
            role: "user".into(),
            content: content.into(),
        }
    }
    pub fn assistant(content: impl Into<String>) -> Self {
        Self {
            role: "assistant".into(),
            content: content.into(),
        }
    }
}

#[derive(Debug)]
pub enum AgentError {
    EmptyConversation,
    MissingApiKey,
    UnknownModel,
    Network(reqwest::Error),
    Provider { status: u16, body: String },
    InvalidResponse,
}

impl std::fmt::Display for AgentError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::EmptyConversation => write!(f, "A conversa está vazia"),
            Self::MissingApiKey => write!(f, "Configure a credencial do provedor"),
            Self::UnknownModel => write!(f, "O modelo não está cadastrado neste provedor"),
            Self::Network(e) => write!(f, "Falha de rede: {e}"),
            Self::Provider { status, body } => {
                write!(f, "Erro do provedor (HTTP {status}): {body}")
            }
            Self::InvalidResponse => write!(f, "Resposta inválida do provedor"),
        }
    }
}
impl std::error::Error for AgentError {}
impl From<reqwest::Error> for AgentError {
    fn from(value: reqwest::Error) -> Self {
        Self::Network(value)
    }
}

/// Compatível com APIs OpenAI Chat Completions, incluindo NVIDIA NIM e llama.cpp server.
/// Provedores com key_env configurado exigem chave; servidores locais podem operar sem chave.
pub async fn chat(
    client: &reqwest::Client,
    provider: &ProviderConfig,
    model: &str,
    api_key: Option<&str>,
    messages: &[ChatMessage],
) -> Result<String, AgentError> {
    if messages.is_empty() {
        return Err(AgentError::EmptyConversation);
    }
    if !provider.models.iter().any(|known| known == model) {
        return Err(AgentError::UnknownModel);
    }
    if provider.key_env.is_some()
        && api_key
            .map(str::trim)
            .filter(|key| !key.is_empty())
            .is_none()
    {
        return Err(AgentError::MissingApiKey);
    }

    let mut request = client.post(&provider.base_url).json(&serde_json::json!({
        "model": model,
        "messages": messages,
        "temperature": 0.7,
        "max_tokens": 2048
    }));
    if let Some(key) = api_key.map(str::trim).filter(|key| !key.is_empty()) {
        request = request.bearer_auth(key);
    }

    let response = request.send().await?;
    let status = response.status();
    let body = response.text().await?;
    if !status.is_success() {
        return Err(AgentError::Provider {
            status: status.as_u16(),
            body,
        });
    }
    let value: serde_json::Value =
        serde_json::from_str(&body).map_err(|_| AgentError::InvalidResponse)?;
    value["choices"][0]["message"]["content"]
        .as_str()
        .map(str::to_owned)
        .ok_or(AgentError::InvalidResponse)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn provider(key_env: Option<&str>) -> ProviderConfig {
        ProviderConfig {
            id: "test".into(),
            display_name: "Test".into(),
            base_url: "http://127.0.0.1:8080/v1/chat/completions".into(),
            models: vec!["local-model".into()],
            protocol: ApiProtocol::OpenAiChatCompletions,
            key_env: key_env.map(str::to_owned),
        }
    }

    #[test]
    fn manual_mode_always_asks() {
        assert_eq!(
            authorize_tool(AgentMode::Manual, ToolRisk::ReadOnly, true),
            PermissionDecision::AskUser
        );
    }

    #[test]
    fn autonomous_mode_still_confirms_dangerous_actions() {
        assert_eq!(
            authorize_tool(AgentMode::Autonomous, ToolRisk::Destructive, true),
            PermissionDecision::AskUser
        );
        assert_eq!(
            authorize_tool(AgentMode::Autonomous, ToolRisk::ExternalSideEffect, true),
            PermissionDecision::AskUser
        );
    }

    #[test]
    fn assisted_mode_only_allows_explicit_read_only_tools() {
        assert_eq!(
            authorize_tool(AgentMode::Assisted, ToolRisk::ReadOnly, true),
            PermissionDecision::Allow
        );
        assert_eq!(
            authorize_tool(AgentMode::Assisted, ToolRisk::ReadOnly, false),
            PermissionDecision::AskUser
        );
        assert_eq!(
            authorize_tool(AgentMode::Assisted, ToolRisk::Reversible, true),
            PermissionDecision::AskUser
        );
    }

    #[test]
    fn parses_cloud_and_local_providers_without_secrets() {
        let yaml = r#"
app:
  name: Astra Rust AI
defaults:
  provider: local
providers:
  nvidia:
    display_name: NVIDIA
    url: https://example.invalid/v1/chat/completions
    key_env: NVIDIA_API_KEY
    models: [nemotron]
  local:
    display_name: llama.cpp
    url: http://127.0.0.1:8080/v1/chat/completions
    key_env: null
    models: [local-model]
"#;
        let config = AppConfig::from_yaml(yaml).expect("valid config");
        assert_eq!(
            config.defaults.as_ref().unwrap().provider.as_deref(),
            Some("local")
        );
        assert!(config.provider("local").unwrap().key_env.is_none());
        assert_eq!(
            config.provider("nvidia").unwrap().key_env.as_deref(),
            Some("NVIDIA_API_KEY")
        );
    }

    #[test]
    fn cloud_provider_requires_key_but_local_provider_does_not() {
        let cloud = provider(Some("NVIDIA_API_KEY"));
        let local = provider(None);
        assert!(matches!(
            chat_validation(&cloud, "local-model", None, &[ChatMessage::user("oi")]),
            Err(AgentError::MissingApiKey)
        ));
        assert!(chat_validation(&local, "local-model", None, &[ChatMessage::user("oi")]).is_ok());
    }
}

#[cfg(test)]
fn chat_validation(
    provider: &ProviderConfig,
    model: &str,
    api_key: Option<&str>,
    messages: &[ChatMessage],
) -> Result<(), AgentError> {
    if messages.is_empty() {
        return Err(AgentError::EmptyConversation);
    }
    if !provider.models.iter().any(|known| known == model) {
        return Err(AgentError::UnknownModel);
    }
    if provider.key_env.is_some()
        && api_key
            .map(str::trim)
            .filter(|key| !key.is_empty())
            .is_none()
    {
        return Err(AgentError::MissingApiKey);
    }
    Ok(())
}

/// JNI bridge used by the Android app. Network work runs on a Rust Tokio runtime
/// on the calling IO dispatcher; no secret is persisted by this library.
#[cfg(target_os = "android")]
mod android_jni {
    use super::{chat, ApiProtocol, ChatMessage, ProviderConfig};
    use jni::objects::{JClass, JString};
    use jni::sys::jstring;
    use jni::JNIEnv;

    #[no_mangle]
    pub extern "system" fn Java_dev_astrarustai_app_RustBridge_nativeChat(
        mut env: JNIEnv,
        _class: JClass,
        base_url: JString,
        model: JString,
        api_key: JString,
        messages_json: JString,
    ) -> jstring {
        let result = (|| -> Result<String, String> {
            let base_url: String = env.get_string(&base_url).map_err(|e| e.to_string())?.into();
            let model: String = env.get_string(&model).map_err(|e| e.to_string())?.into();
            let api_key: String = env.get_string(&api_key).map_err(|e| e.to_string())?.into();
            let messages_json: String = env
                .get_string(&messages_json)
                .map_err(|e| e.to_string())?
                .into();
            let messages: Vec<ChatMessage> = serde_json::from_str(&messages_json)
                .map_err(|e| format!("Histórico inválido: {e}"))?;
            let provider = ProviderConfig {
                id: "android-configured".into(),
                display_name: "Configured provider".into(),
                base_url,
                models: vec![model.clone()],
                protocol: ApiProtocol::OpenAiChatCompletions,
                key_env: if api_key.is_empty() {
                    None
                } else {
                    Some("ANDROID_KEYSTORE".into())
                },
            };
            let runtime = tokio::runtime::Builder::new_current_thread()
                .enable_all()
                .build()
                .map_err(|e| e.to_string())?;
            let client = reqwest::Client::builder()
                .timeout(std::time::Duration::from_secs(90))
                .build()
                .map_err(|e| e.to_string())?;
            runtime
                .block_on(chat(
                    &client,
                    &provider,
                    &model,
                    if api_key.is_empty() {
                        None
                    } else {
                        Some(api_key.as_str())
                    },
                    &messages,
                ))
                .map_err(|e| e.to_string())
        })();
        let output = match result {
            Ok(text) => text,
            Err(error) => format!("ERRO: {error}"),
        };
        env.new_string(output)
            .map(|s| s.into_raw())
            .unwrap_or(std::ptr::null_mut())
    }
}
