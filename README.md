# Micro-ClinicPlus

Aplicação React/TypeScript com API Java 21/Spring Boot, microsserviço Quarkus e
PostgreSQL 16/PostGIS/pgvector.
O frontend usa as APIs para carregar e gravar pacientes, agenda, prontuários e
financeiro; não mantém conjuntos de demonstração embutidos nas telas.

## Iniciar localmente

Requer Node.js, Docker Desktop, Java 21 e Ollama. Crie `.env` com base no
exemplo e troque todos os valores `replace-with-*` por segredos locais:

```powershell
Copy-Item .env.example .env
```

`MEDICAL_DATA_KEY` e `TOTP_ENCRYPTION_KEY` devem ser chaves Base64 independentes
de 32 bytes. Gere cada uma separadamente com:

```powershell
[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
```

Não reutilize uma chave para os dois usos. Mantenha ambas fora do repositório,
em um gerenciador de segredos com acesso restrito, e preserve cópias de
recuperação protegidas e independentes do backup do banco. `MEDICAL_DATA_KEY`
deve permanecer estável enquanto houver prontuários cifrados; `TOTP_ENCRYPTION_KEY`
deve permanecer estável enquanto houver segredos TOTP armazenados. A perda ou
substituição de qualquer uma impede a leitura dos dados cifrados com ela.
Inclua as duas chaves no procedimento de recuperação do banco e teste
periodicamente a restauração em ambiente isolado antes de liberar o serviço.
`RAG_INTERNAL_TOKEN` também deve ser um segredo aleatório, compartilhado entre
Spring Boot e Quarkus, e mantido fora do repositório.

### PostgreSQL com PostGIS e pgvector

O Compose constrói `clinica-postgres:16-postgis-3.5-pgvector-0.8.0`, derivada
de `postgis/postgis:16-3.5` e com pgvector 0.8.0. Construa a imagem e valide
as extensões em um container descartável antes de iniciar Spring/Flyway ou
substituir um container que usa um volume com dados:

Essa tag da imagem base usa Debian 11 Bullseye, cujo suporte LTS terminou em
agosto de 2026; o Dockerfile usa os repositórios de arquivo para poder compilar
o pgvector. Mantenha essa configuração para desenvolvimento local e reavalie a
base antes de qualquer implantação exposta a redes não confiáveis.

```powershell
docker compose build postgres
$preflightId = docker run --detach --rm --health-cmd 'pg_isready -U postgres -d postgres' --health-interval 1s --health-timeout 2s --health-retries 30 --env POSTGRES_PASSWORD=preflight-only clinica-postgres:16-postgis-3.5-pgvector-0.8.0
try {
  $ready = $false
  for ($attempt = 0; $attempt -lt 30; $attempt++) {
    $health = docker inspect --format '{{.State.Health.Status}}' $preflightId
    if ($health -eq 'healthy') { $ready = $true; break }
    Start-Sleep -Seconds 1
  }
  if (-not $ready) { throw "O PostgreSQL de preflight não ficou pronto." }
  docker exec $preflightId psql -U postgres -d postgres -c "SELECT current_setting('server_version') AS postgres_version, name, default_version FROM pg_available_extensions WHERE name IN ('postgis', 'vector') ORDER BY name;"
  if ($LASTEXITCODE -ne 0) { throw "Falha ao consultar as extensões disponíveis." }
  docker exec $preflightId psql -U postgres -d postgres -c "DO `$`$ BEGIN IF current_setting('server_version_num')::integer / 10000 <> 16 OR (SELECT count(*) FROM pg_available_extensions WHERE name IN ('postgis', 'vector')) <> 2 THEN RAISE EXCEPTION 'Preflight exige PostgreSQL 16, PostGIS e pgvector disponíveis'; END IF; END `$`$;"
  if ($LASTEXITCODE -ne 0) { throw "A imagem não passou no preflight." }
} finally {
  docker stop $preflightId
}
```

O container de preflight não monta `postgres-data`. Para um banco existente,
confirme primeiro qual projeto Compose e volume estão ativos e faça/valide um
backup lógico fora do repositório. Exemplo, usando o serviço Compose atual:

```powershell
$container = docker compose ps -q postgres
if (-not $container) { throw "O container PostgreSQL atual não foi encontrado." }
docker inspect --format '{{range .Mounts}}{{.Name}}:{{.Destination}} {{end}}' $container
$backupFile = Join-Path $env:TEMP "clinica-postgres-before-pgvector-$(Get-Date -Format yyyyMMdd-HHmmss).dump"
docker compose exec -T postgres sh -lc 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc -f /tmp/clinica-before-pgvector.dump'
if ($LASTEXITCODE -ne 0) { throw "O backup lógico falhou; não recrie o container." }
docker cp "${container}:/tmp/clinica-before-pgvector.dump" $backupFile
if ($LASTEXITCODE -ne 0) { throw "Não foi possível copiar o backup para fora do container." }
docker exec $container pg_restore -l /tmp/clinica-before-pgvector.dump
if ($LASTEXITCODE -ne 0) { throw "O backup não passou na validação." }
Get-Item $backupFile | Select-Object FullName, Length
```

Depois do backup e do preflight bem-sucedidos, recrie somente o serviço
PostgreSQL. O mapeamento `postgres-data:/var/lib/postgresql/data` permanece;
não execute `docker compose down -v`, `docker volume rm` nem remova o volume.
Faça novamente o preflight no container atualizado antes de iniciar Spring e
permitir que Flyway aplique migrations pendentes:

```powershell
docker compose up -d --no-deps --force-recreate postgres
docker compose ps postgres
```

1. Inicie os serviços:

   ```powershell
   docker compose up -d
   ```

   PostgreSQL 16 com PostGIS e pgvector fica em `127.0.0.1:5433`, Redis em
   `127.0.0.1:6379`. No pgAdmin, registre o servidor usando host `127.0.0.1`,
   porta `5433`, banco/usuário/senha definidos no `.env`.

2. Baixe os modelos locais uma vez e confirme que o Ollama está em execução:

   ```powershell
   ollama --version
   ollama pull llama3.2
   ollama pull nomic-embed-text
   ollama list
   ```

3. Inicie a API Spring Boot para que o Flyway crie o esquema clínico:

   ```powershell
   $env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot"
   $env:DATABASE_PASSWORD = (Get-Content .env | Where-Object { $_ -match '^DATABASE_PASSWORD=' } | Select-Object -First 1) -replace '^DATABASE_PASSWORD=', ''
   $env:JWT_SECRET = (Get-Content .env | Where-Object { $_ -match '^JWT_SECRET=' } | Select-Object -First 1) -replace '^JWT_SECRET=', ''
   $env:MEDICAL_DATA_KEY = (Get-Content .env | Where-Object { $_ -match '^MEDICAL_DATA_KEY=' } | Select-Object -First 1) -replace '^MEDICAL_DATA_KEY=', ''
   $env:TOTP_ENCRYPTION_KEY = (Get-Content .env | Where-Object { $_ -match '^TOTP_ENCRYPTION_KEY=' } | Select-Object -First 1) -replace '^TOTP_ENCRYPTION_KEY=', ''
   $env:BOOTSTRAP_TOKEN = (Get-Content .env | Where-Object { $_ -match '^BOOTSTRAP_TOKEN=' } | Select-Object -First 1) -replace '^BOOTSTRAP_TOKEN=', ''
   $env:RAG_INTERNAL_TOKEN = (Get-Content .env | Where-Object { $_ -match '^RAG_INTERNAL_TOKEN=' } | Select-Object -First 1) -replace '^RAG_INTERNAL_TOKEN=', ''
   .\backend\mvnw.cmd -f backend\pom.xml spring-boot:run
   ```

   Flyway aplica as migrações na inicialização. A especificação OpenAPI e a
   interface Swagger ficam em `http://localhost:8080/v3/api-docs` e
   `http://localhost:8080/swagger-ui.html`.

4. Em outro terminal, inicie o microsserviço RAG Quarkus, depois que o Spring
   tiver aplicado as migrations do banco:

   ```powershell
   $env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot"
   $env:DATABASE_URL = "jdbc:postgresql://localhost:5433/micro_clinicplus"
   $env:DATABASE_USERNAME = (Get-Content .env | Where-Object { $_ -match '^POSTGRES_USER=' } | Select-Object -First 1) -replace '^POSTGRES_USER=', ''
   $env:DATABASE_PASSWORD = (Get-Content .env | Where-Object { $_ -match '^DATABASE_PASSWORD=' } | Select-Object -First 1) -replace '^DATABASE_PASSWORD=', ''
   $env:RAG_INTERNAL_TOKEN = (Get-Content .env | Where-Object { $_ -match '^RAG_INTERNAL_TOKEN=' } | Select-Object -First 1) -replace '^RAG_INTERNAL_TOKEN=', ''
   .\backend\mvnw.cmd -f rag-service\pom.xml quarkus:dev
   ```

   A migration Flyway cria a tabela de embeddings antes de o serviço iniciar.
   Quarkus atende em `http://localhost:8081` e só aceita chamadas internas com
   o token compartilhado; não envie esse token ao frontend.

5. Em outro terminal, inicie o frontend:

   ```powershell
   npm --prefix frontend run dev
   ```

## Dados fictícios locais

O seed opcional só aceita o banco local identificado por `PGAPPNAME`; não o
execute em produção. Ele cria 16 contas de demonstração inativas, 80 pacientes,
64 sessões revogadas e 240 eventos de auditoria. As contas de demonstração não
podem autenticar. O script também substitui os nomes em `tb_usuarios` e
`tb_pacientes` por aliases fictícios. E-mails, CPFs, hashes de senha e estado do
bootstrap não são alterados; mantenha cópia de segurança se quiser preservar
os nomes atuais.

```powershell
docker cp backend\dev\seed-demo-data.sql clinica-postgres-1:/tmp/seed-demo-data.sql
docker exec -e PGAPPNAME=micro-clinicplus-demo-seed clinica-postgres-1 `
  psql -U clinic -d micro_clinicplus -v ON_ERROR_STOP=1 -f /tmp/seed-demo-data.sql
```

É seguro repetir o seed sem duplicar os registros de demonstração.

Para preencher agenda e financeiro locais, execute depois o seed adicional.
Ele cria 3 perfis médicos fictícios sem autenticação habilitada, 72 consultas
fictícias (66 realizadas) e pagamentos para os atendimentos realizados. Os
registros aparecem nas APIs de agenda, caixa e repasses; nenhum valor é
inserido diretamente no front.
O script também é idempotente e protegido para o banco local:

```powershell
docker cp backend\dev\seed-demo-finance.sql clinica-postgres-1:/tmp/seed-demo-finance.sql
docker exec -e PGAPPNAME=micro-clinicplus-finance-seed clinica-postgres-1 `
  psql -U clinic -d micro_clinicplus -v ON_ERROR_STOP=1 -f /tmp/seed-demo-finance.sql
```

Não execute esse script em produção ou em um banco compartilhado.

## Autenticação e acesso

- O primeiro administrador é criado uma única vez por `POST /api/v1/bootstrap/admin`,
  usando `X-Bootstrap-Token` e os campos `name`, `email`, `cpf` e `password`.
  Médicos e administradores usam TOTP. Contas subsequentes são criadas por
  `POST /api/v1/admin/users`; senhas devem ter ao menos 12 caracteres.
- Para provisionar `ROLE_PACIENTE`, o CPF precisa corresponder a um paciente
  ativo. A conta fica vinculada a esse paciente e pode consultar apenas os
  próprios dados, consultas e prontuários.
- O access token JWT dura 15 minutos e fica apenas em memória no frontend. O
  refresh token dura 8 horas em cookie HttpOnly. As operações de escrita
  também exigem CSRF.
- Os cookies de refresh e CSRF usam `SameSite=Strict`. No perfil `prod` ou
  `production`, a API não inicia sem `SECURE_COOKIES=true`; configure HTTPS/TLS 1.3
  no proxy reverso ou balanceador e habilite HSTS nesse ponto. O modo local
  permanece HTTP para desenvolvimento.

## APIs disponíveis

Todos os recursos exigem autenticação, salvo login/2FA/bootstrap. Métodos de
escrita exigem `X-XSRF-TOKEN`. `GET /api/v1/auth/csrf` emite o cookie
`XSRF-TOKEN`. A matriz de acesso é validada na API, não apenas na interface.

| Método e rota | Perfis autorizados | Operação |
|---|---|---|
| `GET /api/v1/pacientes` | admin, médico, recepção | Lista paginada; filtros `q` e `ativo` |
| `GET /api/v1/pacientes/{id}` | admin, médico, recepção | Consulta paciente; registra auditoria |
| `GET /api/v1/pacientes/me` | paciente | Consulta o próprio cadastro |
| `POST /api/v1/pacientes` | admin, recepção | Cadastra paciente e aceite informado; CPF normalizado é único e repetição retorna `409` |
| `PUT /api/v1/pacientes/{id}` | admin, recepção | Atualiza cadastro |
| `POST /api/v1/pacientes/{id}/consentimento` | admin, recepção | Registra aceite LGPD |
| `POST /api/v1/pacientes/me/consentimento` | paciente | Registra o próprio aceite |
| `DELETE /api/v1/pacientes/{id}` | admin, recepção | Inativa sem excluir histórico |
| `GET /api/v1/auditoria/pacientes` | admin | Consulta trilha LGPD |
| `GET /api/v1/medicos` | admin, médico, recepção | Lista médicos ativos; médico vê somente o próprio perfil |
| `POST /api/v1/medicos` | admin | Cria/atualiza perfil CRM, especialidade, preço e percentual de repasse |
| `PUT /api/v1/medicos/{id}/disponibilidade` | admin | Define disponibilidade semanal |
| `GET /api/v1/medicos/{id}/disponibilidade?data=AAAA-MM-DD` | admin, médico, recepção | Lista horários livres/ocupados |
| `GET /api/v1/consultas?inicio=AAAA-MM-DD&fim=AAAA-MM-DD` | admin, médico, recepção, paciente | Lista consultas permitidas ao perfil |
| `POST /api/v1/consultas` | admin, recepção | Agenda consulta de 30 minutos |
| `POST /api/v1/consultas/{id}/cancelamento` | admin, recepção, paciente titular | Cancela com justificativa e sinalizador de antecedência menor que 2h |
| `PATCH /api/v1/consultas/{id}/status` | admin, médico, recepção | Confirma ou registra realização/falta, conforme perfil |
| `GET /api/v1/prontuarios` | médico, paciente | Lista prontuários próprios/do titular |
| `GET /api/v1/prontuarios/{id}` | médico responsável, paciente titular | Consulta conteúdo clínico |
| `GET /api/v1/prontuarios/consulta/{consultaId}` | médico responsável, paciente titular | Consulta prontuário da consulta |
| `POST /api/v1/pacientes/{id}/ia-search` | admin, médico | Busca semântica no histórico e retorna resposta com fontes; paciente deve estar ativo |
| `POST /api/v1/prontuarios` | médico responsável | Registra e finaliza prontuário |
| `POST /api/v1/prontuarios/{id}/prescricoes` | médico responsável | Emite prescrição |
| `POST /api/v1/prontuarios/{id}/exames` | médico responsável | Solicita exame |
| `POST /api/v1/prontuarios/{id}/adendos` | médico responsável | Acrescenta correção sem reabrir prontuário |
| `GET /api/v1/financeiro/caixa?data=AAAA-MM-DD` | admin, recepção | Totais recebidos por forma de pagamento |
| `POST /api/v1/financeiro/pagamentos` | admin, recepção | Registra pagamento da consulta |
| `GET /api/v1/financeiro/repasses?inicio=AAAA-MM-DD&fim=AAAA-MM-DD` | admin, médico | Calcula repasses por período; médico vê o próprio |
| `GET /api/v1/dashboard?data=AAAA-MM-DD` | admin, médico, recepção | Indicadores e próximas consultas do dia |

### Testar o RAG na aplicação

A tela já exibe **Busca no histórico** ao abrir um prontuário como médico. Para
testar, inicie PostgreSQL, Ollama, Spring, Quarkus e frontend conforme as etapas
anteriores; entre com uma conta `ROLE_MEDICO`, abra **Prontuário** e selecione
um paciente com histórico clínico indexado. Use uma pergunta livre ou as
perguntas rápidas e confira as fontes retornadas. Um prontuário finalizado é
indexado após o commit; aguarde a conclusão antes de consultar.

Quando Spring e Quarkus são iniciados como processos no host, o padrão
`http://localhost:8081` atende ao cliente Spring. Se Spring estiver em container,
configure `RAG_SERVICE_URL` com o nome de rede/DNS do container Quarkus, por
exemplo `http://rag-service:8081`; dentro do container Spring, `localhost` aponta
para o próprio Spring. Se Quarkus estiver em container, configure também
`DATABASE_URL` em Spring e Quarkus para o endereço do PostgreSQL na mesma rede,
e `OLLAMA_BASE_URL` para `http://host.docker.internal:11434` quando Ollama estiver
no host Windows, ou para o alias de rede do container Ollama. `localhost` como
padrão para esses serviços só é válido quando eles rodam diretamente no host; os
containers Spring e Quarkus devem apontar para o mesmo banco e compartilhar o token interno.
O Compose atual fornece PostgreSQL e Redis, não define containers Spring, Quarkus
ou Ollama; use os nomes de rede reais ao configurá-los.

A rota exige sessão autorizada e o médico precisa ter consulta ativa não
cancelada associada ao paciente. O banco persistente não é preenchido com
pacientes fictícios; use uma base isolada para smoke tests.

### Respostas de erro

Erros da API usam `application/problem+json`, com `title`, `status`, `detail` e
`instance`. Erros de validação também incluem `errors`, um mapa campo/mensagem
sem repetir os valores enviados. `400` indica dados, JSON ou parâmetros
inválidos; `401` indica sessão ausente, inválida ou expirada; `403` indica
permissão insuficiente ou falha CSRF; `404` indica rota ou registro inexistente;
`409` indica conflito com o estado atual dos dados; e `429` indica limite de
tentativas, com `Retry-After` informando quando tentar novamente. Login e 2FA
mantêm uma mensagem genérica para não revelar se uma conta existe.

O agendamento valida consentimento ativo, disponibilidade, horário futuro,
intervalo de 30 minutos, sobreposição concorrente e débitos particulares
pendentes. A regra de conflito também é garantida por constraint no PostgreSQL.
O prontuário finalizado é imutável; correções são adendos. Os campos clínicos
são cifrados com AES-256-GCM usando `MEDICAL_DATA_KEY`; segredos TOTP também são
cifrados com AES-GCM, usando a chave independente `TOTP_ENCRYPTION_KEY`. A API
migra segredos TOTP legados durante a inicialização e não inicia se não puder
validar ou migrar os valores armazenados. Caixa e repasse usam os pagamentos e
atendimentos efetivamente registrados.

Para criar e testar uma consulta: crie um médico por `POST /api/v1/admin/users`,
cadastre seu perfil em `POST /api/v1/medicos`, defina horários semanais,
cadastre paciente com consentimento e consulte a disponibilidade antes de
agendar.

## Testar no Postman

1. Abra **Import** no Postman e selecione
   `postman/Micro-ClinicPlus.postman_collection.json`.
2. Importe também `postman/Micro-ClinicPlus-Local.postman_environment.json` e
   selecione **Micro-ClinicPlus - Local** no seletor de ambiente. Preencha
   `email` e `password` com credenciais locais válidas; o perfil inicial é
   `ROLE_RECEPCAO` e `baseUrl` aponta para `http://localhost:8080`. Use valores
   locais/secretos para credenciais e não exporte nem compartilhe segredos.
3. Execute **00 - Início e autenticação > Obter cookie CSRF** antes do login e
   de requisições de escrita. A resposta guarda automaticamente `XSRF-TOKEN` em
   `csrfToken`; as requisições usam esse valor no cabeçalho `X-XSRF-TOKEN`, e o
   Postman envia o cookie pelo cookie jar. Se solicitado, permita à coleção
   acessar cookies de `localhost`. Use as variáveis do Environment como
   variáveis normais, não como referências do Postman Vault.
4. Faça login. Para admin ou médico, o login retorna `challengeToken`; informe
   o código TOTP atual e execute **Verificar código 2FA** para receber
   `accessToken`. A collection guarda os tokens automaticamente no Environment
   ativo. Para os demais perfis, o login retorna `accessToken` diretamente.
   `accessToken` dura 15 minutos; **Renovar sessão** usa o cookie HttpOnly
   `refresh_token` e exige o cabeçalho CSRF.
   O cadastro de paciente permite `ROLE_ADMIN` e `ROLE_RECEPCAO`; o CPF é
   normalizado antes da verificação e possui índice único no banco. Repetir o
   POST com o mesmo CPF retorna `409` sem criar outro registro; não é necessário
   enviar CPF em um cabeçalho `Idempotency-Key`.
5. Execute as requisições das pastas por ordem. Após cadastrar paciente,
   configurar perfil/disponibilidade médica e agendar consulta, os IDs das
   respostas são guardados nas variáveis da coleção. Ajuste `date` e
   `appointmentStart` para uma data futura e horário realmente disponível;
   os valores iniciais do ambiente são apenas exemplos.
6. O primeiro administrador só pode ser criado uma vez; configure
   `bootstrapToken` com o segredo local antes de executar essa requisição.
   Use apenas dados fictícios nos testes. A coleção também pode ser gerada
   pela especificação OpenAPI em `http://localhost:8080/v3/api-docs`.

## Verificações

Os testes Spring e Quarkus usam a mesma imagem PostgreSQL customizada. Construa-a
antes das suítes para disponibilizar a tag local usada pelo Testcontainers:

```powershell
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot"
$env:DATABASE_PASSWORD = (Get-Content .env | Where-Object { $_ -match '^DATABASE_PASSWORD=' } | Select-Object -First 1) -replace '^DATABASE_PASSWORD=', ''
$env:JWT_SECRET = (Get-Content .env | Where-Object { $_ -match '^JWT_SECRET=' } | Select-Object -First 1) -replace '^JWT_SECRET=', ''
$env:MEDICAL_DATA_KEY = (Get-Content .env | Where-Object { $_ -match '^MEDICAL_DATA_KEY=' } | Select-Object -First 1) -replace '^MEDICAL_DATA_KEY=', ''
docker compose build postgres
.\backend\mvnw.cmd -f backend\pom.xml test
.\backend\mvnw.cmd -f rag-service\pom.xml test '-DargLine=-Djdk.attach.allowAttachSelf=true'
npm --prefix frontend run lint
npm --prefix frontend run build
```
