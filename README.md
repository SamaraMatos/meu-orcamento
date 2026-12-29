# 💰 Meu Orçamento

Sistema de controle financeiro pessoal desenvolvido em **Java**, com persistência de dados em **PostgreSQL**, integração com **WhatsApp** e utilização da inteligência artificial **Gemini**, do Google.

O projeto permite cadastrar e gerenciar despesas, organizar gastos por categorias, acompanhar o orçamento mensal e criar planejamentos financeiros diretamente pelo WhatsApp.

Além dos comandos tradicionais, o sistema entende mensagens naturais e áudios pelo Gemini: registra gastos, escolhe entre as categorias cadastradas, edita registros, administra planejamentos e responde consultas. Quando o pedido está incompleto ou ambíguo, pergunta antes de executar.

## Conversa por texto e áudio

Exemplos de mensagens (ou mensagens de voz) aceitas:

- “Gastei 35 reais na padaria.”
- “Foram 20 na padaria e 40 de gasolina.”
- “Muda só a categoria do gasto 108 para lazer.”
- “Planeja 150 para um jantar.”
- “O jantar planejado vai custar 180, atualiza para mim.”
- “Pode finalizar o planejamento 3.”
- “Como fica meu saldo com os planejamentos?”

Não é necessário lembrar o nome exato de cada categoria. A IA usa as categorias existentes e seus gastos como contexto. Se houver dúvida entre categorias, pergunta oferecendo opções; usa `Outros` quando nenhuma categoria específica se aplica claramente ou quando você prefere não classificar. Intenção, registro ou valor ambíguos também geram uma pergunta. Categorias novas só são criadas com pedido explícito. Áudios de até **12 MB** são baixados da Meta e enviados ao Gemini em memória, sem salvar o arquivo de voz em disco. A disponibilidade do formato depende do modelo selecionado.

As respostas continuam sendo texto no WhatsApp. Não há geração de voz nem movimentação de dinheiro real.

### Regras da conversa

- Gastos e alterações claros são executados sem uma confirmação extra.
- Exclusão de gastos e abertura de mês exigem `confirmar` ou uma confirmação explícita por áudio. `cancelar` descarta o pedido pendente; não apaga dados.
- A confirmação vale por 15 minutos, pertence ao remetente que pediu e expira se os dados financeiros mudarem.
- Ao editar, campos omitidos mantêm o valor anterior. ID ou descrição devem identificar um único registro.
- Planejamentos continuam sendo previsões: nunca viram gastos ao serem finalizados. Também é possível editar a descrição ou o valor de um planejamento por conversa.
- Uma mensagem pode conter até dez ações. As gravações são feitas na mesma transação: se uma falhar, nenhuma delas é aplicada.
- O modelo não recebe SQL para executar: propõe dados estruturados, validados pelo Java, para operações predefinidas e parametrizadas.
- Os comandos antigos continuam sendo compreendidos. Consultas exatas (`saldo`, `resumo`, `gastos`, `categorias`, `planejamentos`, `menu`) e `confirmar`/`cancelar` funcionam sem chamar o Gemini. Os demais pedidos dependem da API de IA.
- O projeto mantém um único orçamento compartilhado pela família; o histórico da conversa e as confirmações são separados por número.

### Configuração antes de publicar

Configure no ambiente do Render, sem colocar valores secretos no Git:

| Variável | Finalidade |
| --- | --- |
| `DATABASE_URL` | PostgreSQL do projeto, já utilizado anteriormente |
| `GEMINI_API_KEY` | Chave Gemini, já utilizada anteriormente |
| `GEMINI_MODEL` | Opcional; padrão `gemini-3.5-flash-lite`. Escolha um modelo da sua conta com entrada de áudio e saída JSON em `generateContent` |
| `WHATSAPP_TOKEN` | Token de acesso à Meta |
| `WHATSAPP_VERIFY_TOKEN` | Token da verificação inicial GET do webhook |
| `WHATSAPP_NUMEROS_AUTORIZADOS` | Números pessoais autorizados, separados por vírgula, como chegam em `from` |
| **`WHATSAPP_APP_SECRET`** | **Novo e obrigatório:** App Secret do aplicativo Meta, para validar `X-Hub-Signature-256`. Não é o token do WhatsApp nem o Verify Token |
| `WHATSAPP_APP_ID` | Opcional; ID público do aplicativo Meta. Padrão do projeto: `1616275580162886`. Usado para diagnóstico somente leitura do segredo e do aplicativo do token, sem exibir credenciais |
| `WHATSAPP_PHONE_NUMBER_ID` | Opcional; ID do número comercial do projeto. O ID já usado no código permanece como padrão |
| `PORT` | Porta fornecida pelo Render |

O servidor abre a porta antes de preparar o banco para evitar o problema anterior de detecção de porta. `GET /health` responde `503` durante a preparação e `200` quando pronto; use `/health` no health check do Render. Sem App Secret ou números autorizados, o processamento não fica pronto: não existe modo inseguro que aceite eventos sem assinatura. Webhooks sem assinatura válida são rejeitados.

Na inicialização são criadas, se ausentes, `conversa_fila`, `conversa_estado` e `planejamentos`. Não há exclusão ou reinicialização de dados de produção. As operações de preparação anteriores do projeto continuam existindo. O usuário PostgreSQL deve ter permissão de criar tabelas e índices. Falhas de preparação são repetidas com intervalo e têm limites de espera na conexão/SQL.

Só confirme a ativação depois de ver **“Conversas por texto e áudio prontas.”** e `/health` retornar `200`. Teste primeiro `saldo`, depois um pedido ambíguo sem valor (deve perguntar), complete o valor e confira o recibo e a lista de gastos. Use uma despesa real e confirme os números; interpretações de IA podem estar erradas.

### Persistência, repetição e privacidade

A Meta recebe HTTP `200` depois de o evento assinado e autorizado ser persistido, sem esperar a IA. Um trabalhador busca a fila e mantém a ordem das mensagens de cada remetente. Eventos de entrega/leitura não são interpretados como novos pedidos.

O ID da mensagem é único. Gravações financeiras, estado da conversa e recibo são confirmados na mesma transação. Após reinício, um pedido já executado reenvia o recibo salvo sem repetir a despesa. Mensagens antigas da tabela `mensagens_processadas` também são reconhecidas. Se a Meta aceitar uma resposta e a conexão cair antes de confirmar o envio, o **recibo pode chegar novamente**; não há garantia de entrega exatamente uma vez na API externa, mas as operações financeiras dessa fila não são repetidas pelo mesmo ID.

A memória contém no máximo seis pares de mensagens por remetente e expira após 24 horas. Confirmações expiram em 15 minutos. Conteúdo da fila concluída é reduzido e recibos antigos são limpos após sete dias; IDs são preservados para deduplicação. A aplicação não imprime corpos do webhook, transcrições ou respostas da IA nos novos logs. Áudios e o contexto financeiro necessário são transmitidos à Meta/Google conforme suas configurações e políticas; a API pode gerar custos.

### Testes locais

```powershell
mvn test
mvn clean package
```

Os testes usuais usam dados fictícios, HTTP/IA simulados e SQLite em memória, sem chamar WhatsApp, Gemini ou Neon. Incluem categorias inválidas, IDs fracionários, valores inválidos, contexto de áudio, assinatura, parsing de eventos, edição parcial e rollback de lote. O Docker agora executa os testes durante o build, em vez de ignorá-los.

`ConversaPostgresTest` é uma suíte adicional para um PostgreSQL **temporário e local**. Ela só é habilitada com `-Dconversa.postgres.test=true` e exige exatamente `postgresql://teste:teste@127.0.0.1:55439/meuorcamento_test` como `DATABASE_URL`. O servidor temporário precisa aceitar SSL. A suíte limpa **somente esse banco de teste** e verifica deduplicação, retomada de recibos, confirmações e transações. Não aponte testes para o Neon. As credenciais `teste:teste` são exclusivamente fictícias desse ambiente local.

Os testes simulados não garantem a qualidade da interpretação de um áudio real. A validação integrada em produção depende das credenciais e do modelo configurados e deve começar com mensagens curtas.

A aplicação utiliza conceitos de **Programação Orientada a Objetos (POO)**, operações **CRUD**, padrão **DAO**, integração com APIs e deploy no **Render**.

## 💡 Como surgiu o projeto

A ideia do Meu Orçamento surgiu de uma necessidade do dia a dia.

Eu e meu esposo costumávamos utilizar um grupo no WhatsApp para anotar nossas despesas e acompanhar os gastos do mês. Porém, os cálculos precisavam ser feitos manualmente.

Quando comecei a estudar Java e Programação Orientada a Objetos, resolvi transformar essa necessidade em um projeto para praticar o que estava aprendendo.

A primeira versão funcionava pelo terminal, com um menu simples para cadastrar despesas e consultar o saldo.

Conforme fui avançando nos estudos, surgiram novas ideias e o projeto foi evoluindo: implementei a persistência dos dados, novas funcionalidades de controle financeiro e, posteriormente, a integração com o WhatsApp e com o Gemini.

Hoje, além de registrar despesas, consigo consultar informações e conversar com um assistente financeiro diretamente pelo WhatsApp.

O projeto continua em desenvolvimento e tem sido uma oportunidade de aprender na prática, enfrentar desafios e compreender melhor como diferentes tecnologias se comunicam.

## 🚀 Funcionalidades

### 💰 Gerenciamento de despesas
- Cadastrar, consultar, editar e excluir despesas (CRUD).
- Organizar os gastos por categorias.
- Consultar o histórico de despesas registradas.

### 📊 Controle do orçamento
- Definir e acompanhar o orçamento mensal.
- Consultar o total gasto e o saldo disponível.
- Receber alertas quando o orçamento é ultrapassado.
- Visualizar resumos financeiros e gastos por categoria.

### 📅 Planejamento financeiro
- Criar planejamentos para despesas futuras.
- Consultar valores planejados e o saldo projetado.
- Utilizar essas informações para auxiliar nas decisões financeiras.

### 📱 Integração com WhatsApp
- Registrar despesas enviando mensagens.
- Consultar saldos, gastos e resumos financeiros.
- Gerenciar informações financeiras por comandos, sem precisar acessar o terminal.

### 🤖 Assistente financeiro com Gemini
- Fazer perguntas em linguagem natural sobre as finanças.
- Identificar as categorias com maiores despesas.
- Receber análises e sugestões considerando os dados financeiros cadastrados.
- Consultar o impacto de possíveis gastos no orçamento disponível.

## 📸 Demonstração do projeto

Abaixo estão alguns exemplos do Meu Orçamento funcionando diretamente pelo WhatsApp.

### 🤖 Assistente financeiro com Gemini

O assistente utiliza as informações financeiras cadastradas para responder perguntas em linguagem natural e auxiliar nas decisões sobre os gastos.

![Assistente financeiro com Gemini](imagens/assistente-gemini.png)

### 📊 Resumo financeiro

Consulta do orçamento mensal, despesas por categoria, saldo disponível e valores reservados para planejamentos futuros.

![Resumo financeiro mensal](imagens/resumo-financeiro.png)

### 📱 Comandos disponíveis no WhatsApp

O sistema permite cadastrar despesas, consultar informações, gerenciar categorias e criar planejamentos por meio de comandos.

![Comandos do Meu Orçamento](imagens/comandos-whatsapp.png)

### 💰 Cadastro de despesas

Exemplos de despesas registradas diretamente pelo WhatsApp, com atualização automática do total gasto e do saldo disponível.

![Cadastro de despesas](imagens/cadastro-despesas.png)

## 🛠️ Tecnologias utilizadas

- **Java:** linguagem principal utilizada no desenvolvimento da aplicação.
- **PostgreSQL:** banco de dados relacional responsável pelo armazenamento das informações financeiras.
- **JDBC:** comunicação entre a aplicação Java e o banco de dados.
- **WhatsApp (API/Webhook):** integração para receber mensagens, executar comandos e retornar informações financeiras.
- **Google Gemini:** inteligência artificial utilizada para interpretar perguntas em linguagem natural e gerar respostas com base nos dados financeiros.
- **Render:** plataforma utilizada para realizar o deploy da aplicação.
- **Git e GitHub:** versionamento do código-fonte e integração com o processo de deploy.

## ⚙️ Configuração e execução

O Meu Orçamento é uma aplicação Java que utiliza PostgreSQL para persistência dos dados e integrações externas para comunicação com o WhatsApp e com a inteligência artificial Gemini.

### Pré-requisitos

- Java instalado.
- PostgreSQL disponível para conexão.
- Git para clonar o repositório.
- Credenciais válidas para as integrações externas.

### Clonando o projeto

```bash
git clone https://github.com/SamaraMatos/meu-orcamento.git
```

### Configuração do ambiente

A aplicação utiliza variáveis de ambiente para configurar o acesso ao banco de dados e aos serviços externos.

Entre elas:

- `DATABASE_URL`: endereço de conexão com o PostgreSQL.

As demais credenciais devem ser configuradas conforme as integrações utilizadas no projeto.

**Importante:** tokens, senhas, chaves de API e informações de acesso não devem ser incluídos diretamente no código-fonte ou enviados ao GitHub.

### Executando a aplicação

Após configurar o ambiente, abra o projeto em uma IDE compatível com Java, como o Visual Studio Code.

A execução depende da configuração do banco de dados e dos serviços utilizados. Para utilizar a integração com WhatsApp, também é necessário que o serviço responsável pelo recebimento das mensagens esteja ativo.
