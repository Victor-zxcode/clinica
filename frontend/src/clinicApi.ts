import type { Role } from './App'

export type ApiProblem = { detail?: string; title?: string; status?: number }
export type ApiPage<T> = { content: T[]; totalElements: number; totalPages: number; number: number }
export type ApiUser = { name: string; role: Role }
export type Address = {
  logradouro: string
  numero: string
  complemento: string | null
  bairro: string
  cidade: string
  estado: string
  cep: string
}
export type Patient = {
  id: number
  nome: string
  cpf: string
  dataNascimento: string
  telefone: string
  email: string | null
  endereco: Address
  responsavelLegalNome: string | null
  responsavelLegalCpf: string | null
  termoLgpdAceito: boolean
  dataAceiteLgpd: string | null
  ativo: boolean
  criadoEm: string
}
export type Doctor = {
  id: number
  usuarioId: number
  nome: string
  crm: string
  especialidade: string
  valorConsulta: number
  percentualRepasse: number
}
export type Appointment = {
  id: number
  pacienteId: number
  pacienteNome: string
  medicoId: number
  medicoNome: string
  inicio: string
  fim: string
  status: string
  modalidade: string
  valorConsulta: number
  observacoes: string | null
  justificativaCancelamento: string | null
  cancelamentoTardio: boolean
}
export type TimeSlot = { inicio: string; fim: string; disponivel: boolean; consulta: Appointment | null }
export type Dashboard = {
  data: string
  consultasHoje: number
  pendenciasConsentimento: number
  ocupacaoPercentual: number
  faturamentoRecebido: number
  proximasConsultas: Appointment[]
}
export type CashSummary = {
  data: string
  pix: number
  cartaoCredito: number
  cartaoDebito: number
  dinheiro: number
  convenio: number
  total: number
}
export type Payout = {
  medicoId: number
  medicoNome: string
  consultasRealizadas: number
  valorBruto: number
  percentualRepasse: number
  valorRepasse: number
}
export type ClinicalItem = { id: number; titulo: string; detalhes: string | null; criadoEm: string }
export type ClinicalDocument = {
  id: number
  consultaId: number
  pacienteId: number
  pacienteNome: string
  medicoId: number
  medicoNome: string
  queixaPrincipal: string
  anamnese: string
  exameFisico: string | null
  diagnosticoCid10: string | null
  condutaMedica: string
  finalizado: boolean
  criadoEm: string
  finalizadoEm: string | null
  prescricoes: ClinicalItem[]
  exames: ClinicalItem[]
  adendos: ClinicalItem[]
}

export class ClinicApiError extends Error {
  readonly status: number

  constructor(message: string, status: number) {
    super(message)
    this.status = status
  }
}

let currentAccessToken: string | null = null
let refreshRequest: Promise<string> | null = null

export function setCurrentAccessToken(accessToken: string | null) {
  currentAccessToken = accessToken
}

async function csrfToken() {
  const response = await fetch('/api/v1/auth/csrf', { credentials: 'include' })
  if (!response.ok) throw new ClinicApiError('Não foi possível iniciar uma sessão segura.', response.status)
  const cookie = document.cookie.split('; ').find((value) => value.startsWith('XSRF-TOKEN='))
  if (!cookie) throw new ClinicApiError('Token CSRF ausente; atualize a página e tente novamente.', 403)
  return decodeURIComponent(cookie.slice('XSRF-TOKEN='.length))
}

async function refreshAccessToken() {
  if (!refreshRequest) {
    refreshRequest = (async () => {
      const token = await csrfToken()
      const response = await fetch('/api/v1/auth/refresh', {
        method: 'POST',
        credentials: 'include',
        headers: { 'X-XSRF-TOKEN': token },
      })
      if (!response.ok) throw new ClinicApiError('Sua sessão expirou. Entre novamente.', response.status)
      const session = (await response.json()) as { accessToken?: string }
      if (!session.accessToken) throw new ClinicApiError('A resposta de renovação da sessão está incompleta.', 401)
      currentAccessToken = session.accessToken
      return session.accessToken
    })().finally(() => { refreshRequest = null })
  }
  return refreshRequest
}

export async function clinicApi<T>(
  path: string,
  accessToken: string,
  options: { method?: string; body?: unknown } = {},
): Promise<T> {
  const method = options.method ?? 'GET'
  const headers: Record<string, string> = { Authorization: `Bearer ${accessToken}` }
  if (options.body !== undefined) headers['Content-Type'] = 'application/json'
  if (method !== 'GET' && method !== 'HEAD') headers['X-XSRF-TOKEN'] = await csrfToken()

  const send = (token: string) => fetch(path, {
    method,
    credentials: 'include',
    headers: { ...headers, Authorization: `Bearer ${token}` },
    ...(options.body === undefined ? {} : { body: JSON.stringify(options.body) }),
  })
  let response = await send(currentAccessToken ?? accessToken)
  if (response.status === 401) {
    response = await send(await refreshAccessToken())
  }
  if (!response.ok) {
    let message = `Não foi possível concluir a solicitação (HTTP ${response.status}).`
    try {
      const problem = (await response.json()) as ApiProblem
      message = problem.detail ?? problem.title ?? message
    } catch {
      // Some proxies may return a non-JSON error body.
    }
    throw new ClinicApiError(message, response.status)
  }
  if (response.status === 204) return undefined as T
  return (await response.json()) as T
}

export function localDateString(date = new Date()) {
  const year = date.getFullYear()
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return `${year}-${month}-${day}`
}

export function formatDateTime(value: string) {
  return new Intl.DateTimeFormat('pt-BR', { dateStyle: 'short', timeStyle: 'short' }).format(new Date(value))
}

export function formatCurrency(value: number) {
  return new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' }).format(value)
}
