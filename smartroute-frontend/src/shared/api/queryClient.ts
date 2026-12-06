import { QueryClient } from '@tanstack/react-query'
import { isTenantUnavailable } from './client'

/** Uma nova tentativa para falhas passageiras; nenhuma quando falta a transportadora (TEN-030). */
export function shouldRetry(failureCount: number, error: unknown): boolean {
  return !isTenantUnavailable(error) && failureCount < 1
}

export function createQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: { queries: { retry: shouldRetry, staleTime: 10_000 }, mutations: { retry: false } },
  })
}
