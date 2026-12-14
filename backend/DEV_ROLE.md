# Conta de desenvolvimento (`ROLE_DEV`)

`ROLE_DEV` herda as permissões de administração, médico, recepção e paciente. A role exige 2FA e sua atribuição pelo endpoint administrativo é limitada ao endereço definido por `DEV_ALLOWED_EMAIL` (por padrão, `dev@microclinic.com`).

O bootstrap da conta está desativado por padrão. Para habilitá-lo em um ambiente local, configure as variáveis abaixo antes de iniciar o backend:

- `DEV_USER_ENABLED=true`
- `DEV_ALLOWED_EMAIL` e `DEV_USER_EMAIL` com o mesmo endereço autorizado
- `DEV_USER_NAME` e `DEV_USER_CPF` (11 dígitos)
- `DEV_USER_PASSWORD` (mínimo de 12 caracteres)
- `DEV_USER_TOTP_SECRET` (segredo Base32 compatível com o autenticador TOTP)
- `DEV_USER_CRM` (opcional; padrão `CRM/SP 999999`)

Na primeira inicialização, o backend cria o usuário com senha BCrypt, grava o segredo TOTP cifrado usando `TOTP_ENCRYPTION_KEY` e cria seu vínculo de médico. O bootstrap é idempotente para uma conta `ROLE_DEV` já existente; não substitui sua senha ou segredo TOTP já configurados. Se o endereço configurado pertencer a uma conta de outra role, a inicialização falha para evitar elevação de privilégios acidental.

Mantenha senha e segredo TOTP somente em variáveis de ambiente ou gerenciador de segredos; não os grave no repositório. Não habilite `DEV_USER_ENABLED` em produção.