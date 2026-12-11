import { useCallback } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { useAuth } from 'react-oidc-context'

/** Sai da conta descartando antes os dados do servidor em cache (TEN-031). */
export function useSignOut(): () => void {
  const auth = useAuth()
  const queryClient = useQueryClient()
  return useCallback(() => {
    queryClient.clear()
    void auth.signoutRedirect()
  }, [auth, queryClient])
}
