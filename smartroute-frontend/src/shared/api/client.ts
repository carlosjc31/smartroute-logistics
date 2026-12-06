import type { Problem } from './types'
import { getAccessToken } from '../auth/config'

const BASE_URL = import.meta.env.VITE_API_URL ?? ''

/** `type` do 403 de usuário sem transportadora ativa (spec 005, TEN-011). */
export const TENANT_UNAVAILABLE_TYPE = 'urn:smartroute:problem:tenant-unavailable'

export class ApiError extends Error {
  readonly status: number
  readonly type: string | undefined
  readonly fieldErrors: Record<string, string>

  constructor(status: number, problem: Problem) {
    super(problem.detail ?? problem.title ?? `Erro ${status}`)
    this.status = status
    this.type = problem.type
    this.fieldErrors = problem.errors ?? {}
  }
}

/** O usuário está autenticado, mas sem transportadora ativa: tentar de novo não adianta. */
export function isTenantUnavailable(error: unknown): boolean {
  return error instanceof ApiError && error.status === 403 && error.type === TENANT_UNAVAILABLE_TYPE
}

export async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const token = getAccessToken()
  let response: Response
  try {
    response = await fetch(`${BASE_URL}${path}`, {
      ...init,
      headers: {
        'Content-Type': 'application/json',
        Accept: 'application/json',
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...init?.headers,
      },
    })
  } catch {
    throw new ApiError(0, { detail: 'Não foi possível conectar ao servidor.' })
  }

  if (!response.ok) {
    const problem: Problem = await response.json().catch(() => ({}))
    throw new ApiError(response.status, problem)
  }
  return (await response.json()) as T
}
