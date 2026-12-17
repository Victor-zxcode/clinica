# Especificação Técnica: Implementação da ROLE_DEV para Testes de Integração

## 1. Visão Geral e Motivação

### O que queremos adicionar
Uma nova Role de sistema chamada `ROLE_DEV` no enum `Role.java` e na configuração de segurança do Spring Security, acompanhada de hierarquia global de permissões e vínculo de domínio clínico para testes.

### Motivação
Durante o ciclo de desenvolvimento e homologação local, o desenvolvedor precisa alternar constantemente entre perfis (Administrador, Médico, Recepção e Paciente) para validar novos fluxos e APIs. A `ROLE_DEV` funcionará como um papel de "Super-Usuário de Desenvolvimento", permitindo testar todas as rotas e funcionalidades do ecossistema Micro-ClinicPlus utilizando uma única conta, reduzindo o tempo de troca de contexto e simplificando os testes de integração de ponta a ponta.

---

## 2. Análise Prévia e Cuidados de Impacto (O que verificar antes de alterar)

Antes de realizar qualquer alteração no código, é fundamental entender como o modelo atual de autorização e domínio funciona:

1. **Estrutura do Enum `Role.java` e 2FA**:
   - *Como funciona hoje*: `UserAccount` possui um único papel armazenado como `VARCHAR` na coluna `tb_usuarios.role`. O enum `Role.java` possui o método `requiresTwoFactor()`, exigindo 2FA para `ADMIN` e `MEDICO`.
   - *Cuidados*: A `ROLE_DEV` **deve exigir 2FA obrigatório**, pois uma conta com super-privilégios não pode possuir proteção inferior às demais.

2. **Diferença entre Autorização do Spring Security e Vínculo de Domínio Clínico**:
   - *Como funciona hoje*: O Spring Security valida a permissão via `@PreAuthorize("hasRole('MEDICO')")`. No entanto, na camada de serviço (`ClinicService.java`), a gravação de prontuários, prescrições, exames e buscas RAG exige que o `UserAccount.id` esteja cadastrado na tabela `tb_medicos`.
   - *Cuidados*: Dar bypass nas anotações do Spring Security não é suficiente. Se a conta `DEV` tentar gravar um prontuário sem ter um registro correspondente em `tb_medicos`, o sistema lançará um erro de negócio ou `NullPointerException`. A conta `DEV` precisa de um vínculo médico de testes válido.

3. **Segurança de Provisionamento (Trava contra Escalação de Privilégios)**:
   - *Como funciona hoje*: O endpoint `/api/v1/admin/users` permite que administradores criem novos usuários atribuindo qualquer `Role`.
   - *Cuidados*: A `ROLE_DEV` não pode ser atribuível por qualquer administrador via requisição comum. Deve haver uma trava de segurança no backend que restrinja a criação da `ROLE_DEV` a um e-mail fixo pré-configurado (ex: `dev@microclinic.com` via `application.yml`).

4. **Trilha de Auditoria LGPD (`tb_auditoria_lgpd`)**:
   - *Como funciona hoje*: Todas as consultas de histórico de pacientes e prontuários registram o `usuario_id` e o `papel` na tabela de auditoria imutável.
   - *Cuidados*: As ações executadas pela `ROLE_DEV` devem ser devidamente registradas com a role `DEV`, mantendo a auditoria 100% autêntica e transparente.

---

## 3. Guia Passo a Passo de Implementação e Código

### Passo 1: Atualização do Enum `Role.java`
Adicionar a constante `DEV` e incluí-la no segundo fator obrigatório (2FA).

```java
package com.microclinicplus.api.auth;

public enum Role {
    ADMIN("ROLE_ADMIN"),
    MEDICO("ROLE_MEDICO"),
    RECEPCAO("ROLE_RECEPCAO"),
    PACIENTE("ROLE_PACIENTE"),
    DEV("ROLE_DEV"); // Nova Role de Desenvolvimento

    private final String authority;

    Role(String authority) {
        this.authority = authority;
    }

    public boolean requiresTwoFactor() {
        // DEV exige 2FA obrigatoriamente
        return this == ADMIN || this == MEDICO || this == DEV;
    }

    public String getAuthority() {
        return authority;
    }
}
```

---

### Passo 2: Configuração da Hierarquia de Roles no Spring Security (`SecurityConfig.java`)
Configurar o bean `RoleHierarchy` para que `ROLE_DEV` herde todas as permissões de `ADMIN`, `MEDICO`, `RECEPCAO` e `PACIENTE`.

```java
package com.microclinicplus.api.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;

@Configuration
public class SecurityConfig {

    @Bean
    public RoleHierarchy roleHierarchy() {
        RoleHierarchyImpl hierarchy = new RoleHierarchyImpl();
        hierarchy.setHierarchy("""
            ROLE_DEV > ROLE_ADMIN
            ROLE_DEV > ROLE_MEDICO
            ROLE_DEV > ROLE_RECEPCAO
            ROLE_DEV > ROLE_PACIENTE
            ROLE_ADMIN > ROLE_RECEPCAO
        """);
        return hierarchy;
    }
}
```

---

### Passo 3: Restrição de Provisionamento no `AuthService.java`
Garantir que apenas a conta de desenvolvedor autorizada possa receber a `ROLE_DEV`.

```java
@Value("${app.security.dev-allowed-email:dev@microclinic.com}")
private String allowedDevEmail;

public UserAccountDTO createUserAccount(CreateUserRequest request) {
    if (request.getRole() == Role.DEV) {
        if (!request.getEmail().equalsIgnoreCase(allowedDevEmail)) {
            throw new BusinessException("A atribuição da ROLE_DEV é restrita ao e-mail de desenvolvimento configurado.");
        }
    }
    // Lógica padrão de criação...
}
```

---

### Passo 4: Seed do Usuário e Perfil Médico de Testes (`V14__seed_dev_user.sql`)
Criar o usuário `DEV` e o vínculo com a tabela de médicos no ambiente de testes/desenvolvimento via Flyway.

```sql
-- Migration V14: Provisionamento do Usuário DEV para Testes
INSERT INTO tb_usuarios (id, email, senha_hash, role, ativo, dois_fatores_ativo, criado_em)
VALUES (
    'a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a11',
    'dev@microclinic.com',
    '$2a$12$eImiTXuWVxfM37uY4JANjOL.8Wz7zJvQxY1bZ6K7sE6xH5qG5Jb1a', -- Hash BCrypt
    'DEV',
    true,
    true,
    NOW()
) ON CONFLICT (email) DO NOTHING;

-- Registro de Médico para Testes de Domínio Clínico (RAG / Prontuários)
INSERT INTO tb_medicos (id, usuario_id, nome, crm, especialidade, ativo, criado_em)
VALUES (
    'b1eebc99-9c0b-4ef8-bb6d-6bb9bd380a22',
    'a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a11',
    'Desenvolvedor de Testes',
    'CRM/SP 999999',
    'Clínica Geral',
    true,
    NOW()
) ON CONFLICT (crm) DO NOTHING;
```

---

## 4. Resultado Esperado

1. **Acesso Unificado**: A conta `dev@microclinic.com` consegue autenticar via `/api/v1/auth/login` (com validação 2FA) e acessar qualquer endpoint (`/api/v1/admin/**`, `/api/v1/clinic/**`, `/api/v1/reception/**`, `/api/v1/patient/**`).
2. **Integração Clínica & RAG Completa**: Ao realizar chamadas de criação de prontuário ou busca de histórico via RAG, o `ClinicService` identifica o `medico_id` de testes e processa o fluxo relacional/vetorial sem exceções.
3. **Auditoria LGPD Transparente**: As operações aparecem registradas na `tb_auditoria_lgpd` sob a role `DEV`.
4. **Proteção de Provisionamento**: Nenhuma outra conta criada por administradores consegue receber `ROLE_DEV`.

---

## 5. Plano de Testes Automatizados

### Teste 1: Validação de Hierarquia no SecurityContext (`SecurityRoleHierarchyTest.java`)
```java
@SpringBootTest
class SecurityRoleHierarchyTest {

    @Autowired
    private RoleHierarchy roleHierarchy;

    @Test
    void roleDevDevePossuirTodasAsPermissoesSubordinadas() {
        var authorities = roleHierarchy.getReachableGrantedAuthorities(
            List.of(new SimpleGrantedAuthority("ROLE_DEV"))
        ).stream().map(GrantedAuthority::getAuthority).toList();

        assertThat(authorities).contains(
            "ROLE_DEV",
            "ROLE_ADMIN",
            "ROLE_MEDICO",
            "ROLE_RECEPCAO",
            "ROLE_PACIENTE"
        );
    }
}
```

### Teste 2: Validação de Bloqueio de Provisionamento (`AuthServiceDevSecurityTest.java`)
```java
@SpringBootTest
class AuthServiceDevSecurityTest {

    @Autowired
    private AuthService authService;

    @Test
    void deveBloquearCriacaoDeRoleDevParaEmailNaoAutorizado() {
        var request = new CreateUserRequest("invasor@microclinic.com", "Senha123!", Role.DEV);

        assertThatThrownBy(() -> authService.createUserAccount(request))
            .isInstanceOf(BusinessException.class)
            .hasMessageContaining("restrita ao e-mail de desenvolvimento");
    }
}
```

### Teste 3: Integração de Endpoint Clínico e RAG com `ROLE_DEV` (`ClinicDevIntegrationTest.java`)
```java
@SpringBootTest
@AutoConfigureMockMvc
class ClinicDevIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @WithMockUser(username = "dev@microclinic.com", roles = {"DEV"})
    void usuarioDevDeveAcessarRotasDeAdminEMedicoComSucesso() throws Exception {
        // Acesso à Rota Admin
        mockMvc.perform(get("/api/v1/admin/audit-logs"))
               .andExpect(status().isOk());

        // Acesso à Rota Clínica (Busca RAG)
        mockMvc.perform(post("/api/v1/clinic/history/search")
               .contentType(MediaType.APPLICATION_JSON)
               .content("{\"pacienteId\":\"paciente-999\",\"pergunta\":\"Quais as alergias?\"}"))
               .andExpect(status().isOk());
    }
}
```
