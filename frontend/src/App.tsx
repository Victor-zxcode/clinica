import { useEffect, useState, type FormEvent, type KeyboardEvent, type ReactNode } from 'react'
import { ClinicWorkspace } from './ClinicWorkspace'
import { setCurrentAccessToken } from './clinicApi'
import './login.css'

type IconName = 'shield' | 'lock' | 'medical' | 'clipboard' | 'settings' | 'mail' | 'eye' | 'eyeOff' | 'arrow' | 'help'
export type Role = 'ROLE_ADMIN' | 'ROLE_MEDICO' | 'ROLE_RECEPCAO' | 'ROLE_PACIENTE'
type AuthResponse = {
  requiresTwoFactor: boolean
  accessToken: string | null
  challengeToken: string | null
  expiresInSeconds: number
  role: Role | null
  name: string | null
}
type AuthUser = { name: string; role: Role }
type ApiProblem = { detail?: string; title?: string }
type AuthStep = 'credentials' | 'two-factor' | 'authenticated'

let sessionRestore: Promise<AuthResponse> | null = null

class ApiError extends Error {
  readonly status: number

  constructor(message: string, status: number) {
    super(message)
    this.status = status
  }
}

function Icon({ name }: { name: IconName }) {
  const paths: Record<IconName, ReactNode> = {
    shield: (
      <>
        <path d="M12 3.2 19 6v5.1c0 4.7-2.9 8-7 9.7-4.1-1.7-7-5-7-9.7V6l7-2.8Z" />
        <path d="M12 8v7m-3.5-3.5h7" />
      </>
    ),
    lock: (
      <>
        <rect x="5" y="10" width="14" height="10" rx="2" />
        <path d="M8 10V7a4 4 0 1 1 8 0v3m-4 4v2" />
      </>
    ),
    medical: <path d="M8 4v5a4 4 0 0 0 8 0V4m-5 5h2m-5 5a5 5 0 0 0 10 0v-1m-5 6v2m-3 0h6M7 4h2m6 0h2" />,
    clipboard: (
      <>
        <rect x="5" y="4" width="14" height="16" rx="2" />
        <path d="M9 8h6m-6 4h6m-6 4h3" />
      </>
    ),
    settings: (
      <>
        <circle cx="12" cy="12" r="4" />
        <path d="m19.4 15 .1.1-1.5 2.6-.2-.1a2 2 0 0 0-2.2 0l-.2.1h-3l-.1-.2a2 2 0 0 0-1.1-1.3l-.2-.1-1.5-2.6.1-.2a2 2 0 0 0 0-2.2l-.1-.2 1.5-2.6.2.1a2 2 0 0 0 2.2 0l.2-.1h3l.1.2a2 2 0 0 0 1.3 1.1l.2.1 1.5 2.6-.1.2a2 2 0 0 0 0 2.2Z" />
      </>
    ),
    mail: (
      <>
        <rect x="3.5" y="5.5" width="17" height="13" rx="2" />
        <path d="m5 7 7 5.5L19 7" />
      </>
    ),
    eye: (
      <>
        <path d="M3 12s3.2-6 9-6 9 6 9 6-3.2 6-9 6-9-6-9-6Z" />
        <circle cx="12" cy="12" r="2.5" />
      </>
    ),
    eyeOff: (
      <>
        <path d="m3 3 18 18M10.6 6.2A9.8 9.8 0 0 1 12 6c5.8 0 9 6 9 6a13.6 13.6 0 0 1-3.1 3.6M6.2 6.2C4.1 7.6 3 12 3 12s3.2 6 9 6c1 0 1.9-.2 2.7-.5" />
        <path d="M9.9 9.9a3 3 0 0 0 4.2 4.2" />
      </>
    ),
    arrow: <path d="M5 12h14m-6-6 6 6-6 6" />,
    help: (
      <>
        <circle cx="12" cy="12" r="9" />
        <path d="M9.6 9a2.5 2.5 0 1 1 4.4 1.6c-1.2 1.2-2 1.4-2 3m0 3h.01" />
      </>
    ),
  }

  return (
    <svg
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      {paths[name]}
    </svg>
  )
}

async function getCsrfToken() {
  const response = await fetch('/api/v1/auth/csrf', { credentials: 'include' })
  if (!response.ok) {
    throw new ApiError('Não foi possível iniciar uma sessão segura. Tente novamente.', response.status)
  }
  const csrfCookie = document.cookie
    .split('; ')
    .find((cookie) => cookie.startsWith('XSRF-TOKEN='))
  if (!csrfCookie) {
    throw new ApiError('Não foi possível iniciar uma sessão segura. Tente novamente.', response.status)
  }
  return decodeURIComponent(csrfCookie.slice('XSRF-TOKEN='.length))
}

async function postAuth<T>(path: string, body?: unknown): Promise<T> {
  const csrfToken = await getCsrfToken()
  const response = await fetch(`/api/v1/auth/${path}`, {
    method: 'POST',
    credentials: 'include',
    headers: {
      'Content-Type': 'application/json',
      'X-XSRF-TOKEN': csrfToken,
    },
    ...(body === undefined ? {} : { body: JSON.stringify(body) }),
  })

  if (!response.ok) {
    const contentType = response.headers.get('content-type') ?? ''
    let detail = ''
    if (contentType.includes('json')) {
      try {
        const problem = (await response.json()) as ApiProblem
        detail = problem.detail ?? problem.title ?? ''
      } catch {
        detail = ''
      }
    } else {
      const responseText = await response.text()
      if (responseText.trim() && !responseText.trimStart().startsWith('<')) {
        detail = responseText.trim()
      }
    }

    if (!detail && response.status === 403) {
      detail = 'Solicitação bloqueada (HTTP 403). Atualize a página e tente novamente.'
    } else if (!detail && response.status === 429) {
      detail = 'Muitas tentativas. Aguarde 15 minutos antes de tentar novamente.'
    } else if (!detail) {
      detail = `Não foi possível concluir a solicitação (HTTP ${response.status}). Tente novamente.`
    }
    throw new ApiError(detail, response.status)
  }

  if (response.status === 204) return undefined as T
  return (await response.json()) as T
}

function requestSessionRestore() {
  if (!sessionRestore) {
    sessionRestore = postAuth<AuthResponse>('refresh').finally(() => {
      sessionRestore = null
    })
  }
  return sessionRestore
}

function App() {
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [twoFactorCode, setTwoFactorCode] = useState('')
  const [challengeToken, setChallengeToken] = useState<string | null>(null)
  const [showPassword, setShowPassword] = useState(false)
  const [capsLock, setCapsLock] = useState(false)
  const [emailError, setEmailError] = useState('')
  const [passwordError, setPasswordError] = useState('')
  const [codeError, setCodeError] = useState('')
  const [message, setMessage] = useState('')
  const [step, setStep] = useState<AuthStep>('credentials')
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [user, setUser] = useState<AuthUser | null>(null)
  const [accessToken, setAccessToken] = useState<string | null>(null)

  useEffect(() => {
    let cancelled = false

    async function restoreSession() {
      try {
        const session = await requestSessionRestore()
        if (!cancelled) finishAuthentication(session)
      } catch (error) {
        if (!cancelled && (!(error instanceof ApiError) || error.status !== 401)) {
          setMessage(error instanceof Error ? error.message : 'Não foi possível verificar sua sessão.')
        }
      }
    }

    function finishAuthentication(session: AuthResponse) {
      if (!session.accessToken || !session.role || !session.name) {
        throw new Error('A resposta de autenticação está incompleta.')
      }
      setAccessToken(session.accessToken)
      setCurrentAccessToken(session.accessToken)
      setUser({ name: session.name, role: session.role })
      setStep('authenticated')
    }

    void restoreSession()
    return () => {
      cancelled = true
    }
  }, [])

  function validateEmail() {
    if (!email.trim()) {
      setEmailError('Informe seu e-mail institucional.')
      return false
    }
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim())) {
      setEmailError('Informe um e-mail válido.')
      return false
    }
    setEmailError('')
    return true
  }

  function validatePassword() {
    if (!password) {
      setPasswordError('Informe sua senha.')
      return false
    }
    setPasswordError('')
    return true
  }

  function finishAuthentication(session: AuthResponse) {
    if (!session.accessToken || !session.role || !session.name) {
      throw new Error('A resposta de autenticação está incompleta.')
    }
    setAccessToken(session.accessToken)
    setCurrentAccessToken(session.accessToken)
    setUser({ name: session.name, role: session.role })
    setChallengeToken(null)
    setStep('authenticated')
    setMessage('')
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setMessage('')

    if (step === 'credentials') {
      const validEmail = validateEmail()
      const validPassword = validatePassword()
      if (!validEmail || !validPassword) {
        if (!validEmail) document.querySelector<HTMLInputElement>('#email')?.focus()
        else document.querySelector<HTMLInputElement>('#password')?.focus()
        return
      }
    } else if (step === 'two-factor' && !/^\d{6}$/.test(twoFactorCode)) {
      setCodeError('Informe o código de verificação de 6 dígitos.')
      document.querySelector<HTMLInputElement>('#two-factor-code')?.focus()
      return
    }

    setIsSubmitting(true)
    try {
      if (step === 'credentials') {
        const data = new FormData(event.currentTarget)
        const response = await postAuth<AuthResponse>('login', {
          email: email.trim(),
          password,
          role: data.get('role'),
        })

        if (response.requiresTwoFactor && response.challengeToken) {
          setChallengeToken(response.challengeToken)
          setPassword('')
          setStep('two-factor')
          return
        }
        finishAuthentication(response)
      } else if (step === 'two-factor' && challengeToken) {
        const response = await postAuth<AuthResponse>('2fa/verify', {
          challengeToken,
          code: twoFactorCode,
        })
        finishAuthentication(response)
      }
    } catch (error) {
      setMessage(error instanceof Error ? error.message : 'Não foi possível concluir o acesso.')
    } finally {
      setIsSubmitting(false)
    }
  }

  async function handleLogout() {
    setIsSubmitting(true)
    try {
      await postAuth<void>('logout')
      setAccessToken(null)
      setCurrentAccessToken(null)
      setUser(null)
      setStep('credentials')
      setChallengeToken(null)
      setTwoFactorCode('')
      setMessage('Sua sessão foi encerrada.')
    } catch (error) {
      setMessage(error instanceof Error ? error.message : 'Não foi possível encerrar a sessão.')
    } finally {
      setIsSubmitting(false)
    }
  }

  function handlePasswordKeyUp(event: KeyboardEvent<HTMLInputElement>) {
    setCapsLock(event.getModifierState('CapsLock'))
  }

  if (step === 'authenticated' && accessToken && user) {
    return (
      <ClinicWorkspace
        user={user}
        accessToken={accessToken}
        onLogout={() => void handleLogout()}
        logoutMessage={message}
        isLoggingOut={isSubmitting}
      />
    )
  }

  const roleLabels: Record<Role, string> = {
    ROLE_ADMIN: 'Administrador',
    ROLE_MEDICO: 'Médico',
    ROLE_RECEPCAO: 'Recepção',
    ROLE_PACIENTE: 'Paciente',
  }

  return (
    <main className="login-layout">
      <aside className="brand-panel" aria-labelledby="brand-name">
        <div className="brand-content">
          <a className="brand" href="./" aria-label="Micro-ClinicPlus, página inicial">
            <span className="brand-mark"><Icon name="shield" /></span>
            <span className="brand-copy">
              <span className="brand-name" id="brand-name">Micro-ClinicPlus</span>
              <span className="brand-caption">Gestão clínica integrada</span>
            </span>
          </a>
          <section className="intro">
            <span className="eyebrow">PORTAL DE ACESSO SEGURO</span>
            <h1>Cuidado em cada detalhe. Segurança em cada acesso.</h1>
            <p>
              Um espaço de trabalho confiável para conectar profissionais,
              recepção e gestão da clínica.
            </p>
          </section>
          <div className="security-points" aria-label="Compromissos de segurança">
            <article className="security-point">
              <span className="point-icon"><Icon name="shield" /></span>
              <span>
                <strong>Acesso por perfil</strong>
                <span>Permissões para cada função na clínica.</span>
              </span>
            </article>
            <article className="security-point">
              <span className="point-icon"><Icon name="lock" /></span>
              <span>
                <strong>Privacidade em primeiro lugar</strong>
                <span>Proteção dos dados clínicos e pessoais.</span>
              </span>
            </article>
          </div>
        </div>
        <footer className="compliance">
          <span><Icon name="lock" /> Acesso seguro</span>
          <span className="compliance-divider" aria-hidden="true" />
          <span>Compromisso com a LGPD</span>
        </footer>
      </aside>

      <section className="form-panel" aria-labelledby="form-title">
        <div className="login-card">
          <header className="card-heading">
            <span className="mobile-brand-mark"><Icon name="shield" /></span>
            <span className="eyebrow">
              {step === 'two-factor' ? 'VERIFICAÇÃO DE SEGURANÇA' : 'BEM-VINDO(A) DE VOLTA'}
            </span>
            <h2 id="form-title">
              {step === 'authenticated'
                ? `Olá, ${user?.name}`
                : step === 'two-factor'
                  ? 'Confirme sua identidade'
                  : 'Acesse sua conta'}
            </h2>
            <p>
              {step === 'two-factor'
                ? 'Digite o código de 6 dígitos do seu aplicativo autenticador.'
                : step === 'authenticated'
                  ? `Acesso confirmado como ${user ? roleLabels[user.role] : 'usuário'}.`
                  : 'Entre com suas credenciais institucionais para continuar.'}
            </p>
          </header>

          {step === 'authenticated' && accessToken && user ? (
            <div className="authenticated-state">
              <p className="form-message" role="status">
                Sua sessão está protegida. O token de acesso permanece somente na memória desta página.
              </p>
              <button className="submit-button" type="button" disabled={isSubmitting} onClick={handleLogout}>
                {isSubmitting ? 'Encerrando sessão...' : 'Sair da conta'}
              </button>
            </div>
          ) : (
            <form id="login-form" noValidate onSubmit={handleSubmit}>
              {step === 'credentials' ? (
                <>
                  <fieldset className="role-field">
                    <legend>Perfil de acesso</legend>
                    <div className="role-options">
                      <label className="role-option">
                        <input type="radio" name="role" value="ROLE_MEDICO" defaultChecked />
                        <span className="role-option-content"><Icon name="medical" /> Médico</span>
                      </label>
                      <label className="role-option">
                        <input type="radio" name="role" value="ROLE_RECEPCAO" />
                        <span className="role-option-content"><Icon name="clipboard" /> Recepção</span>
                      </label>
                      <label className="role-option">
                        <input type="radio" name="role" value="ROLE_ADMIN" />
                        <span className="role-option-content"><Icon name="settings" /> Administrador</span>
                      </label>
                    </div>
                  </fieldset>

                  <div className="field">
                    <label htmlFor="email">E-mail institucional</label>
                    <div className="input-wrap" aria-invalid={Boolean(emailError)}>
                      <Icon name="mail" />
                      <input
                        id="email"
                        name="email"
                        type="email"
                        autoComplete="username"
                        placeholder="nome@clinica.com.br"
                        aria-describedby="email-error"
                        aria-invalid={Boolean(emailError)}
                        value={email}
                        onChange={(event) => {
                          setEmail(event.target.value)
                          if (emailError) setEmailError('')
                        }}
                      />
                    </div>
                    <span className="field-error" id="email-error" role="alert">{emailError}</span>
                  </div>

                  <div className="field">
                    <label htmlFor="password">Senha</label>
                    <div className="input-wrap" aria-invalid={Boolean(passwordError)}>
                      <Icon name="lock" />
                      <input
                        id="password"
                        name="password"
                        type={showPassword ? 'text' : 'password'}
                        autoComplete="current-password"
                        placeholder="Digite sua senha"
                        aria-describedby="password-error caps-lock"
                        aria-invalid={Boolean(passwordError)}
                        value={password}
                        onChange={(event) => {
                          setPassword(event.target.value)
                          if (passwordError) setPasswordError('')
                        }}
                        onKeyUp={handlePasswordKeyUp}
                        onBlur={() => setCapsLock(false)}
                      />
                      <button
                        className="password-toggle"
                        type="button"
                        aria-label={showPassword ? 'Ocultar senha' : 'Mostrar senha'}
                        aria-pressed={showPassword}
                        onClick={() => setShowPassword((visible) => !visible)}
                      >
                        <Icon name={showPassword ? 'eyeOff' : 'eye'} />
                      </button>
                    </div>
                    {capsLock && <span className="field-hint" id="caps-lock">Caps Lock está ativado.</span>}
                    <span className="field-error" id="password-error" role="alert">{passwordError}</span>
                  </div>

                  <div className="form-options">
                    <button
                      className="text-button"
                      type="button"
                      onClick={() => setMessage(
                        'A recuperação de senha ficará disponível quando o fluxo de redefinição for implementado.',
                      )}
                    >
                      Esqueceu a senha?
                    </button>
                  </div>
                </>
              ) : (
                <>
                  <div className="field">
                    <label htmlFor="two-factor-code">Código do aplicativo autenticador</label>
                    <div className="input-wrap" aria-invalid={Boolean(codeError)}>
                      <Icon name="lock" />
                      <input
                        id="two-factor-code"
                        name="code"
                        type="text"
                        inputMode="numeric"
                        autoComplete="one-time-code"
                        maxLength={6}
                        placeholder="000000"
                        aria-describedby="code-error"
                        aria-invalid={Boolean(codeError)}
                        value={twoFactorCode}
                        onChange={(event) => {
                          setTwoFactorCode(event.target.value.replace(/\D/g, '').slice(0, 6))
                          if (codeError) setCodeError('')
                        }}
                      />
                    </div>
                    <span className="field-error" id="code-error" role="alert">{codeError}</span>
                  </div>
                  <div className="form-options">
                    <button
                      className="text-button"
                      type="button"
                      onClick={() => {
                        setChallengeToken(null)
                        setTwoFactorCode('')
                        setMessage('')
                        setStep('credentials')
                      }}
                    >
                      Voltar ao login
                    </button>
                  </div>
                </>
              )}

              {message && <p className="form-message" role="alert">{message}</p>}

              <button className="submit-button" type="submit" disabled={isSubmitting}>
                {isSubmitting
                  ? 'Verificando...'
                  : step === 'two-factor'
                    ? 'Validar código e acessar'
                    : 'Entrar no sistema'}
                {!isSubmitting && <Icon name="arrow" />}
              </button>
            </form>
          )}

          {step !== 'authenticated' && (
            <p className="support-note">
              <Icon name="help" />
              Precisa de ajuda? Entre em contato com o administrador da clínica.
            </p>
          )}
        </div>
        <footer className="page-footer">Micro-ClinicPlus <span aria-hidden="true">·</span> Acesso restrito</footer>
      </section>
    </main>
  )
}

export default App
