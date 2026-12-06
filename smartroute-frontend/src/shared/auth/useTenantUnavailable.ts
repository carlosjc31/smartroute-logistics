import { useCallback, useSyncExternalStore } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { isTenantUnavailable } from '../api/client'

/** Verdadeiro se alguma consulta ou ação recebeu o 403 de transportadora indisponível (TEN-030). */
export function useTenantUnavailable(): boolean {
  const queryClient = useQueryClient()
  const subscribe = useCallback(
    (onChange: () => void) => {
      const unsubscribeQueries = queryClient.getQueryCache().subscribe(onChange)
      const unsubscribeMutations = queryClient.getMutationCache().subscribe(onChange)
      return () => {
        unsubscribeQueries()
        unsubscribeMutations()
      }
    },
    [queryClient],
  )
  const snapshot = () =>
    queryClient.getQueryCache().getAll().some((query) => isTenantUnavailable(query.state.error)) ||
    queryClient.getMutationCache().getAll().some((mutation) => isTenantUnavailable(mutation.state.error))
  return useSyncExternalStore(subscribe, snapshot)
}
