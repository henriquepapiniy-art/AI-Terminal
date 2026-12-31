# AI-Terminal

Agente de conversa em Rust para Termux e Linux. O mesmo aplicativo pode conversar com **APIs externas** ou com um **servidor de IA local**, usando endpoints compatíveis com OpenAI Chat Completions. Você escolhe o provedor por variável de ambiente; não precisa manter dois projetos.

## Requisitos

- Rust/Cargo (1.85 ou mais recente)
- Um provedor de IA compatível com `/chat/completions`
- Internet para APIs externas; para IA local, um servidor de modelo ativo no dispositivo ou em outro computador da rede

## Instalação

```bash
git clone https://github.com/henriquepapiniy-art/AI-Terminal.git
cd AI-Terminal
```

## Opção 1: API externa

```bash
export AI_TERMINAL_PROVIDER=api
export AI_TERMINAL_BASE_URL='https://api.openai.com/v1'
export AI_TERMINAL_MODEL='SEU_MODELO_COMPATIVEL'
export AI_TERMINAL_API_KEY='SUA_CHAVE'
cargo run --release
```

## Opção 2: IA local com Ollama

Inicie o Ollama e baixe/prepare um modelo compatível no dispositivo ou computador que hospedará a IA. Com o servidor local ativo:

```bash
export AI_TERMINAL_PROVIDER=local
export AI_TERMINAL_BASE_URL='http://127.0.0.1:11434/v1'
export AI_TERMINAL_MODEL='llama3.2'
unset AI_TERMINAL_API_KEY
cargo run --release
```

A porta padrão acima é a interface compatível com OpenAI do Ollama. Para `llama.cpp` ou outro servidor compatível, informe a URL-base correspondente em `AI_TERMINAL_BASE_URL`. Se o modelo estiver em outro computador, use o endereço desse computador em vez de `127.0.0.1`; mantenha o servidor protegido e não o exponha diretamente à internet.

No modo `local`, `AI_TERMINAL_API_KEY` é opcional e nenhum cabeçalho de autenticação é enviado quando a variável está vazia. No modo `api`, a chave é obrigatória. O padrão, quando `AI_TERMINAL_PROVIDER` não é definido, é `api`.

> Observação: o AI-Terminal conecta-se ao servidor local; ele não instala nem inicia automaticamente o runtime/modelo. Rodar modelos no próprio celular depende da memória e capacidade do aparelho. Também é possível usar o celular como cliente de um modelo hospedado em um PC na mesma rede.

## Comandos

- `/help`: ajuda
- `/provider`: mostra provedor, modelo e endpoint ativos (nunca mostra a chave)
- `/files`: lista o primeiro nível de `workspace/`
- `/read arquivo.txt`: lê um arquivo dentro de `workspace/`
- `/write arquivo.txt`: pede confirmação antes de criar/substituir um arquivo
- `/exit`: encerra

O aplicativo não executa comandos de shell. A leitura e a escrita ficam restritas ao diretório `workspace/`; a escrita exige confirmação. Este é um MVP: ainda não possui chamadas de ferramentas autônomas, memória persistente nem instalador de um comando.

## Segurança

Não coloque chaves no código, no README ou em commits. Configure-as apenas no ambiente local. Para servidores locais em rede, use uma rede confiável e autenticação/firewall quando disponíveis.

## Limitações

A compatibilidade depende do servidor oferecer `/chat/completions` e aceitar o formato de mensagens. Custos, limites e disponibilidade das APIs dependem do provedor e do modelo escolhido.


## Interface web local (Termux)

O AI-Terminal inclui uma interface web local, em português, que conversa com os modelos configurados no FreeLLMAPI. A interface própria fica em `web/` e o servidor local em `web/server.mjs`.

Depois de instalar com `bash scripts/install-termux.sh`:

1. Abra o painel FreeLLMAPI em `http://127.0.0.1:5173` e crie a conta local.
2. Configure os provedores e gere uma chave unificada no FreeLLMAPI.
3. Abra o AI-Terminal em `http://127.0.0.1:4173`.
4. Entre em **Configurações**, informe a chave unificada e salve.
5. Volte para **Conversas** e selecione um modelo disponível.

O servidor web do AI-Terminal escuta somente em `127.0.0.1`. A chave unificada é armazenada em `~/.config/ai-terminal/web-config.json` com permissão de arquivo restrita (0600). O histórico da conversa fica apenas na memória da página e é perdido ao recarregá-la.

Para iniciar apenas a interface AI-Terminal:

```bash
cd ~/AI-Terminal
bash scripts/start-web.sh
```

O painel FreeLLMAPI é um serviço separado e precisa estar em execução para o chat funcionar. A integração usa a API compatível com OpenAI em `http://127.0.0.1:3001/v1`.


## Instalação rápida no Termux (Android)

O repositório é público. Não é necessário GitHub CLI, login, token ou autenticação. O primeiro download usa o arquivo TAR público do GitHub, então não depende do Git instalado no Termux.

```bash
pkg update -y && pkg install -y curl tar && mkdir -p ~/AI-Terminal && curl -fL https://codeload.github.com/henriquepapiniy-art/AI-Terminal/tar.gz/refs/heads/feat/hybrid-ai-core | tar -xz --strip-components=1 -C ~/AI-Terminal && cd ~/AI-Terminal && bash scripts/install-termux.sh
```

O instalador instala Rust, Node.js e dependências, executa `cargo test --workspace`, compila o núcleo e inicia a interface local. Também baixa o FreeLLMAPI como arquivo público, sem autenticação.

## Instalação rápida no Debian x86_64 (Compaq)

```bash
sudo apt-get update && sudo apt-get install -y curl tar && mkdir -p ~/AI-Terminal && curl -fL https://codeload.github.com/henriquepapiniy-art/AI-Terminal/tar.gz/refs/heads/feat/hybrid-ai-core | tar -xz --strip-components=1 -C ~/AI-Terminal && cd ~/AI-Terminal && bash scripts/install-debian.sh
```

O instalador Debian instala as ferramentas de compilação, executa os testes e compila o binário de release. Depois, execute `source ~/.profile && ai-terminal`. A interface web pode ser iniciada com `cd ~/AI-Terminal && bash scripts/start-web.sh`.

**Nota:** os instaladores não solicitam login no GitHub nem usam `gh auth`. O núcleo híbrido atual oferece roteamento explícito entre provedor local/API e memória SQLite local; ele ainda não carrega modelos por conta própria nem implementa MoE ou busca semântica.
