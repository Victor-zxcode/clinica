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
export type SemanticHistoryStreamHandlers = {
  onToken: (fragment: string) => void
  onSources: (sources: SemanticHistorySource[]) => void
}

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

export async function streamSemanticHistory(
  patientId: number,
  question: string,
  accessToken: string,
  handlers: SemanticHistoryStreamHandlers,
  signal?: AbortSignal,
): Promise<void> {
  const path = `/api/v1/pacientes/${patientId}/ia-search/stream?${new URLSearchParams({ pergunta: question })}`
  const requestToken = currentAccessToken ?? accessToken
  const send = (token: string) => apiFetch(path, {
    method: 'GET',
    credentials: 'include',
    headers: { Authorization: `Bearer ${token}`, Accept: 'text/event-stream' },
    ...(signal ? { signal } : {}),
  })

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
    if (signal?.aborted) throw new DOMException('The operation was aborted.', 'AbortError')
    response = await send(retryToken)
    if (response.status === 401) expireSession(retryToken)
  }
  if (!response.ok) throw await apiErrorFromResponse(response)
  if (!response.headers.get('content-type')?.toLowerCase().includes('text/event-stream')) {
    throw new ApiRequestError('A API retornou um formato inesperado para a busca do histórico.', response.status)
  }
  if (!response.body) {
    throw new ApiRequestError('A transmissão do histórico foi encerrada antes de iniciar.', 0)
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  let completed = false

  const dispatch = (block: string) => {
    let event = 'message'
    const data: string[] = []
    for (const line of block.split(/\r?\n/)) {
      if (!line || line.startsWith(':')) continue
      const separator = line.indexOf(':')
      const field = separator < 0 ? line : line.slice(0, separator)
      let value = separator < 0 ? '' : line.slice(separator + 1)
      if (value.startsWith(' ')) value = value.slice(1)
      if (field === 'event') event = value
      if (field === 'data') data.push(value)
    }
    const payload = data.join('\n')
    if (event === 'token') {
      handlers.onToken(payload)
    } else if (event === 'sources') {
      try {
        const sources: unknown = JSON.parse(payload)
        if (!Array.isArray(sources)) throw new Error('Invalid sources payload')
        handlers.onSources(sources as SemanticHistorySource[])
      } catch {
        throw new ApiRequestError('Não foi possível carregar as referências do histórico.', response.status)
      }
    } else if (event === 'complete') {
      completed = true
    } else if (event === 'error') {
      throw new ApiRequestError(payload || 'Não foi possível concluir a busca do histórico clínico.', 500)
    }
  }

  try {
    while (true) {
      const { value, done } = await reader.read()
      buffer += decoder.decode(value, { stream: !done })
      let boundary = /\r?\n\r?\n/.exec(buffer)
      while (boundary) {
        dispatch(buffer.slice(0, boundary.index))
        buffer = buffer.slice(boundary.index + boundary[0].length)
        boundary = /\r?\n\r?\n/.exec(buffer)
      }
      if (done) {
        if (buffer.trim()) dispatch(buffer)
        break
      }
    }
  } catch (error) {
    await reader.cancel(error).catch(() => undefined)
    if (error instanceof TypeError && !signal?.aborted) {
      throw new ApiRequestError('A transmissão do histórico foi interrompida. Verifique sua conexão e tente novamente.', 0)
    }
    throw error
  } finally {
    reader.releaseLock()
  }

  if (!completed) {
    throw new ApiRequestError('A transmissão do histórico foi encerrada antes da conclusão.', 0)
  }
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
