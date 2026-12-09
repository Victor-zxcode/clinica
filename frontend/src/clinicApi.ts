import type { Role } from './App'
import { apiErrorFromResponse, apiFetch, ApiRequestError } from './apiErrors'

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
export type SemanticHistorySource = { consultaId: number; dataConsulta: string; medicoNome: string }
export type SemanticHistorySearchResponse = { resposta: string; fontes: SemanticHistorySource[] }

export { ApiRequestError as ClinicApiError }

let currentAccessToken: string | null = null
let sessionGeneration = 0
let refreshRequest: { generation: number; promise: Promise<string> } | null = null
let onSessionExpired: (() => void) | null = null

export function setCurrentAccessToken(accessToken: string | null) {
  if (currentAccessToken !== accessToken) {
    sessionGeneration += 1
    refreshRequest = null
  }
  currentAccessToken = accessToken
}

export function setSessionExpiredHandler(handler: (() => void) | null) {
  onSessionExpired = handler
}

function expireSession(rejectedToken: string) {
  if (currentAccessToken !== rejectedToken) return
  setCurrentAccessToken(null)
  onSessionExpired?.()
}

async function csrfToken() {
  const response = await apiFetch('/api/v1/auth/csrf', { credentials: 'include' })
  if (!response.ok) throw await apiErrorFromResponse(response, 'session')
  const cookie = document.cookie.split('; ').find((value) => value.startsWith('XSRF-TOKEN='))
  if (!cookie) throw new ApiRequestError('A sessão segura expirou. Atualize a página e tente novamente.', 403)
  return decodeURIComponent(cookie.slice('XSRF-TOKEN='.length))
}

async function refreshAccessToken(rejectedToken: string) {
  if (currentAccessToken && currentAccessToken !== rejectedToken) {
    return currentAccessToken
  }

  const generation = sessionGeneration
  if (refreshRequest?.generation === generation) return refreshRequest.promise

  const promise = (async () => {
    const token = await csrfToken()
    const response = await apiFetch('/api/v1/auth/refresh', {
      method: 'POST',
      credentials: 'include',
      headers: { 'X-XSRF-TOKEN': token },
    })
    if (!response.ok) throw await apiErrorFromResponse(response, 'session')
    const session = (await response.json()) as { accessToken?: string }
    if (!session.accessToken) throw new ApiRequestError('A resposta de renovação da sessão está incompleta. Entre novamente.', 401)
    if (generation !== sessionGeneration) {
      if (currentAccessToken) return currentAccessToken
      throw new ApiRequestError('A sessão foi encerrada. Entre novamente para continuar.', 401)
    }
    currentAccessToken = session.accessToken
    return session.accessToken
  })()
  refreshRequest = { generation, promise }
  try {
    return await promise
  } finally {
    if (refreshRequest?.promise === promise) refreshRequest = null
  }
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

  const send = (token: string) => apiFetch(path, {
    method,
    credentials: 'include',
    headers: { ...headers, Authorization: `Bearer ${token}` },
    ...(options.body === undefined ? {} : { body: JSON.stringify(options.body) }),
  })
  const requestToken = currentAccessToken ?? accessToken
  let response = await send(requestToken)
  if (response.status === 401) {
    let retryToken: string
    try {
      retryToken = currentAccessToken && currentAccessToken !== requestToken
        ? currentAccessToken
        : await refreshAccessToken(requestToken)
    } catch (error) {
      const latestToken = currentAccessToken
      if (!latestToken || latestToken === requestToken) {
        expireSession(requestToken)
        throw error
      }
      retryToken = latestToken
    }
    response = await send(retryToken)
    if (response.status === 401) expireSession(retryToken)
  }
  if (!response.ok) throw await apiErrorFromResponse(response)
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
