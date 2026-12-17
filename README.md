# AI-Terminal

Agente de conversa em Rust para Termux e Linux. Usa uma API de chat compatível com o formato OpenAI Chat Completions; o modelo e o provedor são configurados pelo usuário.

## Requisitos

- Rust/Cargo (1.85 ou mais recente)
- Uma chave de API válida de um provedor compatível
- Conexão com a internet para conversar com o modelo

## Instalação e execução

```bash
git clone https://github.com/henriquepapiniy-art/AI-Terminal.git
cd AI-Terminal
cargo run --release
```

Configure antes de iniciar (substitua pelos dados fornecidos pelo seu provedor):

```bash
export AI_TERMINAL_BASE_URL='https://api.openai.com/v1'
export AI_TERMINAL_MODEL='SEU_MODELO_COMPATIVEL'
export AI_TERMINAL_API_KEY='SUA_CHAVE'
cargo run --release
```

Não coloque chaves no código, no README ou em commits. A variável de ambiente é usada apenas no processo atual.

## Comandos

- `/help`: ajuda
- `/files`: lista o primeiro nível de `workspace/`
- `/read arquivo.txt`: lê um arquivo dentro de `workspace/`
- `/write arquivo.txt`: pede confirmação antes de criar/substituir um arquivo
- `/exit`: encerra

O aplicativo não executa comandos de shell. A leitura e a escrita ficam restritas ao diretório `workspace/`; a escrita exige confirmação. Este é um MVP: ainda não possui chamadas de ferramentas autônomas, memória persistente nem instalador de um comando.

## Limitações

A compatibilidade depende do provedor oferecer um endpoint `/chat/completions` e aceitar o formato de mensagens. Custos, limites e disponibilidade dependem do provedor e do modelo escolhido.
