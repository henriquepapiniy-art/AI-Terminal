# AI-Terminal Core

Primeiro módulo da arquitetura híbrida do AI-Terminal.

## O que existe nesta etapa

- **Roteador de provedores:** seleciona execução local ou API externa conforme disponibilidade, preferência local e classificação básica da tarefa.
- **Memória persistente:** grava mensagens por conversa em SQLite e recupera as mensagens recentes em ordem cronológica.
- **Testes unitários:** cobrem seleção de provedor, indisponibilidade e persistência.

## Testar

Na raiz do repositório:

```bash
cargo test --manifest-path crates/ai-core/Cargo.toml
```

## Limites desta etapa

Este módulo ainda não carrega modelos, não implementa inferência MoE e não faz embeddings ou busca semântica. A memória atual é um histórico estruturado por conversa; recuperação vetorial e sumarização serão etapas posteriores. O roteador também recebe a disponibilidade dos provedores como configuração: a integração com os clientes local/API será feita na próxima etapa.

O banco deve ser criado em um diretório privado do usuário, por exemplo `~/.local/share/ai-terminal/memory.sqlite3` no Linux ou um caminho equivalente no Termux. Não grave dados de conversa dentro do repositório.
