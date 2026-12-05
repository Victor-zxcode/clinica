# Micro-ClinicPlus

O repositório contém a interface React/TypeScript em `frontend/` e a API Java
21/Spring Boot em `backend/`. A fase atual implementa a autenticação de
usuários registrados; não há contas ou credenciais de demonstração.

## Iniciar a stack local

Requer Node.js, Docker Desktop e Java 21. Crie `.env` a partir do exemplo e
substitua cada valor `replace-with-*` por um segredo local aleatório antes de
iniciar os serviços:

```powershell
Copy-Item .env.example .env
```

1. Inicie o Docker Desktop e os serviços de desenvolvimento:

   ```powershell
   docker compose up -d
   ```

   PostgreSQL 16 com PostGIS fica disponível em `localhost:5433`, e Redis em
   `localhost:6379`.
   As credenciais padrão são para desenvolvimento local; não as utilize em
   outros ambientes.

2. Em um terminal, inicie a API:

   ```powershell
   $env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot"
   $env:DATABASE_PASSWORD = (Get-Content .env | Where-Object { $_ -match '^DATABASE_PASSWORD=' } | Select-Object -First 1) -replace '^DATABASE_PASSWORD=', ''
   $env:JWT_SECRET = (Get-Content .env | Where-Object { $_ -match '^JWT_SECRET=' } | Select-Object -First 1) -replace '^JWT_SECRET=', ''
   $env:BOOTSTRAP_TOKEN = (Get-Content .env | Where-Object { $_ -match '^BOOTSTRAP_TOKEN=' } | Select-Object -First 1) -replace '^BOOTSTRAP_TOKEN=', ''
   .\backend\mvnw.cmd -f backend\pom.xml spring-boot:run
   ```

3. Em outro terminal, inicie o frontend:

   ```powershell
   npm --prefix frontend run dev
   ```

   Abra o endereço local exibido pelo Vite. A documentação OpenAPI fica em
   `http://localhost:8080/swagger-ui.html`.

## Verificações

```powershell
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot"
$env:DATABASE_PASSWORD = (Get-Content .env | Where-Object { $_ -match '^DATABASE_PASSWORD=' } | Select-Object -First 1) -replace '^DATABASE_PASSWORD=', ''
$env:JWT_SECRET = (Get-Content .env | Where-Object { $_ -match '^JWT_SECRET=' } | Select-Object -First 1) -replace '^JWT_SECRET=', ''
.\backend\mvnw.cmd -f backend\pom.xml test
npm --prefix frontend run lint
npm --prefix frontend run build
```

## Autenticação

- Para iniciar a clínica sem credenciais padrão, configure `BOOTSTRAP_TOKEN`
  com pelo menos 32 caracteres aleatórios. Depois de iniciar a API, faça uma
  única chamada `POST /api/v1/bootstrap/admin` com o token no header
  `X-Bootstrap-Token` e os campos `name`, `email`, `cpf` e `password` no JSON.
  Essa rota só funciona enquanto não houver administrador e o segredo não é
  armazenado no banco.
- O bootstrap retorna a chave e a URI TOTP do administrador; configure um app
  autenticador imediatamente e mantenha essa informação em local seguro.
  Administradores autenticados podem provisionar outras contas com
  `POST /api/v1/admin/users` (Bearer JWT e CSRF); senhas devem ter ao menos
  12 caracteres. Médicos e administradores recebem sua configuração TOTP na
  resposta de criação.
- `POST /api/v1/auth/login` valida e-mail, senha e perfil; após cinco erros a
  conta fica bloqueada por 15 minutos. Também há limite de cinco tentativas de
  login/2FA por IP a cada 15 minutos.
- `POST /api/v1/auth/2fa/verify` verifica TOTP para médicos e administradores
  antes da emissão do token.
- O JWT de acesso dura 15 minutos e fica apenas na memória do frontend. O
  refresh token dura 8 horas, fica em cookie `HttpOnly` e é rotacionado a cada
  uso.
- `POST /api/v1/auth/refresh` restaura uma sessão; `POST /api/v1/auth/logout`
  revoga o refresh token. As requisições usam CSRF por cookie/header.

Para produção, configure `JWT_SECRET` com uma chave própria e
`SECURE_COOKIES=true`; os valores padrão servem apenas para desenvolvimento
local.
