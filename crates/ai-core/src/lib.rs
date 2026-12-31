//! Núcleo inicial do AI-Terminal: roteamento explícito e memória SQLite.
//!
//! O roteador escolhe entre execução local e API externa com base na
//! disponibilidade e no tipo de tarefa. Ele não executa modelos por si só.

use rusqlite::{Connection, params};
use std::path::Path;
use thiserror::Error;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Provider {
    Local,
    Cloud,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TaskKind {
    General,
    PrivateContext,
    LargeReasoning,
    ToolPlanning,
}

#[derive(Debug, Clone, Copy)]
pub struct RouterConfig {
    pub local_available: bool,
    pub cloud_available: bool,
    /// Prefere execução local quando os dois provedores estão disponíveis.
    pub prefer_local: bool,
}

#[derive(Debug, Error, PartialEq, Eq)]
pub enum RouterError {
    #[error("nenhum provedor de IA está disponível")]
    NoProviderAvailable,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct RouteDecision {
    pub provider: Provider,
    pub reason: &'static str,
}

pub fn route(task: TaskKind, config: RouterConfig) -> Result<RouteDecision, RouterError> {
    match (config.local_available, config.cloud_available) {
        (false, false) => Err(RouterError::NoProviderAvailable),
        (true, false) => Ok(RouteDecision {
            provider: Provider::Local,
            reason: "somente o provedor local está disponível",
        }),
        (false, true) => Ok(RouteDecision {
            provider: Provider::Cloud,
            reason: "somente a API externa está disponível",
        }),
        (true, true) => {
            if task == TaskKind::PrivateContext || config.prefer_local {
                Ok(RouteDecision {
                    provider: Provider::Local,
                    reason: if task == TaskKind::PrivateContext {
                        "tarefa marcada como contexto privado"
                    } else {
                        "preferência de execução local"
                    },
                })
            } else {
                Ok(RouteDecision {
                    provider: Provider::Cloud,
                    reason: "tarefa pode usar o provedor externo disponível",
                })
            }
        }
    }
}

#[derive(Debug, Error)]
pub enum MemoryError {
    #[error("erro SQLite: {0}")]
    Sqlite(#[from] rusqlite::Error),
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Message {
    pub id: i64,
    pub conversation_id: String,
    pub role: String,
    pub content: String,
    pub created_at: String,
}

/// Memória persistente local. O banco é criado no caminho informado pelo chamador.
pub struct MemoryStore {
    connection: Connection,
}

impl MemoryStore {
    pub fn open(path: impl AsRef<Path>) -> Result<Self, MemoryError> {
        let connection = Connection::open(path)?;
        connection.execute_batch(
            "PRAGMA journal_mode = WAL;
             PRAGMA foreign_keys = ON;
             CREATE TABLE IF NOT EXISTS messages (
                 id INTEGER PRIMARY KEY AUTOINCREMENT,
                 conversation_id TEXT NOT NULL,
                 role TEXT NOT NULL,
                 content TEXT NOT NULL,
                 created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
             );
             CREATE INDEX IF NOT EXISTS idx_messages_conversation_id_id
                 ON messages(conversation_id, id DESC);",
        )?;
        Ok(Self { connection })
    }

    pub fn save_message(
        &self,
        conversation_id: &str,
        role: &str,
        content: &str,
    ) -> Result<i64, MemoryError> {
        self.connection.execute(
            "INSERT INTO messages (conversation_id, role, content)
             VALUES (?1, ?2, ?3)",
            params![conversation_id, role, content],
        )?;
        Ok(self.connection.last_insert_rowid())
    }

    /// Retorna as mensagens mais recentes em ordem cronológica.
    pub fn recent(
        &self,
        conversation_id: &str,
        limit: usize,
    ) -> Result<Vec<Message>, MemoryError> {
        let mut statement = self.connection.prepare(
            "SELECT id, conversation_id, role, content, created_at
             FROM (
                 SELECT id, conversation_id, role, content, created_at
                 FROM messages
                 WHERE conversation_id = ?1
                 ORDER BY id DESC
                 LIMIT ?2
             )
             ORDER BY id ASC",
        )?;
        let rows = statement.query_map(params![conversation_id, limit as i64], |row| {
            Ok(Message {
                id: row.get(0)?,
                conversation_id: row.get(1)?,
                role: row.get(2)?,
                content: row.get(3)?,
                created_at: row.get(4)?,
            })
        })?;
        rows.collect::<Result<Vec<_>, _>>().map_err(MemoryError::from)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn private_context_prefers_local_provider() {
        let decision = route(
            TaskKind::PrivateContext,
            RouterConfig {
                local_available: true,
                cloud_available: true,
                prefer_local: false,
            },
        )
        .expect("a provider is available");
        assert_eq!(decision.provider, Provider::Local);
    }

    #[test]
    fn falls_back_to_cloud_when_local_is_unavailable() {
        let decision = route(
            TaskKind::General,
            RouterConfig {
                local_available: false,
                cloud_available: true,
                prefer_local: true,
            },
        )
        .expect("cloud provider is available");
        assert_eq!(decision.provider, Provider::Cloud);
    }

    #[test]
    fn reports_when_no_provider_is_available() {
        let result = route(
            TaskKind::General,
            RouterConfig {
                local_available: false,
                cloud_available: false,
                prefer_local: true,
            },
        );
        assert_eq!(result, Err(RouterError::NoProviderAvailable));
    }

    #[test]
    fn persists_and_returns_recent_messages_in_order() {
        let dir = tempfile::tempdir().expect("temporary directory");
        let db_path = dir.path().join("memory.sqlite3");
        let memory = MemoryStore::open(&db_path).expect("open database");
        memory.save_message("chat-1", "user", "Olá").expect("save user");
        memory.save_message("chat-1", "assistant", "Oi!").expect("save assistant");

        let messages = memory.recent("chat-1", 10).expect("read messages");
        assert_eq!(messages.len(), 2);
        assert_eq!(messages[0].role, "user");
        assert_eq!(messages[1].content, "Oi!");
    }
}
