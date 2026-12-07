export type ApiErrorContext = 'request' | 'login' | 'session'

export class ApiRequestError extends Error {
  readonly status: number

  constructor(message: string, status: number) {
    super(message)
    this.name = 'ApiRequestError'
    this.status = status
  }
}

export async function apiFetch(
  input: RequestInfo | URL,
  init?: RequestInit,
): Promise<Response> {
  try {
    return await fetch(input, init)
  } catch (error) {
    if (error instanceof TypeError) {
      throw new ApiRequestError('Não foi possível conectar à API. Verifique sua conexão e tente novamente.', 0)
    }
    throw error
  }
}

export async function apiErrorFromResponse(
  response: Response,
  context: ApiErrorContext = 'request',
): Promise<ApiRequestError> {
  let detail = ''
  const contentType = response.headers.get('content-type') ?? ''

  if (contentType.includes('json')) {
    try {
      const problem = (await response.json()) as { detail?: string; title?: string }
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

  return new ApiRequestError(apiErrorMessage(response.status, detail, context), response.status)
}

export function apiErrorMessage(
  status: number,
  detail = '',
  context: ApiErrorContext = 'request',
) {
  const normalizedDetail = detail.trim()
  const lowerDetail = normalizedDetail.toLocaleLowerCase('pt-BR')

  if (status === 0) return 'Não foi possível conectar à API. Verifique sua conexão e tente novamente.'
  if (status === 400 || status === 422) {
    return normalizedDetail || 'Confira os dados informados e tente novamente.'
  }
  if (status === 401) {
    if (context === 'login') return normalizedDetail || 'E-mail, senha ou código de verificação inválido.'
    return 'Sua sessão expirou. Entre novamente para continuar.'
  }
  if (status === 403) {
    if (lowerDetail.includes('csrf')) {
      return normalizedDetail || 'A sessão segura expirou. Atualize a página e tente novamente.'
    }
    return normalizedDetail || 'Você não tem permissão para realizar esta ação.'
  }
  if (status === 404) return normalizedDetail || 'O registro solicitado não foi encontrado.'
  if (status === 409) return normalizedDetail || 'Esta ação não pode ser concluída por causa do estado atual dos dados.'
  if (status === 429) return 'Muitas tentativas. Aguarde alguns minutos antes de tentar novamente.'
  if (status >= 500) return 'A API encontrou um problema. Tente novamente mais tarde.'
  return normalizedDetail || `Não foi possível concluir a solicitação (HTTP ${status}).`
}
