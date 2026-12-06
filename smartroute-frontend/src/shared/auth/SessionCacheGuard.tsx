import { useState, type ReactNode } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { useAuth } from 'react-oidc-context'

/**
 * Descarta o cache do TanStack Query quando a sessão passa a ser de outro usuário (ou termina), antes de
 * renderizar qualquer tela: o usuário novo nunca vê dados da sessão anterior (TEN-031).
 */
export function SessionCacheGuard({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient()
  const sub = useAuth().user?.profile.sub
  const [cachedFor, setCachedFor] = useState(sub)

  if (cachedFor !== sub) {
    queryClient.clear()
    setCachedFor(sub)
    return null
  }
  return children
}
