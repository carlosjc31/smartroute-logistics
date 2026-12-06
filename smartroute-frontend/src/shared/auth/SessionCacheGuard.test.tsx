import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider, useQuery } from '@tanstack/react-query'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { useAuth, type AuthContextProps } from 'react-oidc-context'
import { SessionCacheGuard } from './SessionCacheGuard'
import { UserMenu } from './UserMenu'

vi.mock('react-oidc-context', () => ({ useAuth: vi.fn() }))

const signoutRedirect = vi.fn().mockResolvedValue(undefined)

function signedIn(sub: string | undefined) {
  vi.mocked(useAuth).mockReturnValue({
    isAuthenticated: sub !== undefined,
    user: sub ? { profile: { sub, preferred_username: sub } } : null,
    signoutRedirect,
  } as unknown as AuthContextProps)
}

/** Página que só lê o cache: mostra o que estiver guardado para a chave, sem buscar de novo. */
function TripsFromCache({ seen }: { seen: (value: string | undefined) => void }) {
  const trips = useQuery({ queryKey: ['trips'], queryFn: () => new Promise<string>(() => {}), staleTime: Infinity })
  seen(trips.data)
  return <p>{trips.data ?? 'sem dados'}</p>
}

describe('SessionCacheGuard', () => {
  let client: QueryClient

  beforeEach(() => {
    client = new QueryClient()
    client.setQueryData(['trips'], 'viagens da transportadora A')
    signoutRedirect.mockClear()
  })

  const tree = (seen: (value: string | undefined) => void) => (
    <QueryClientProvider client={client}>
      <SessionCacheGuard>
        <UserMenu />
        <TripsFromCache seen={seen} />
      </SessionCacheGuard>
    </QueryClientProvider>
  )

  // @req TEN-031
  it('o usuário seguinte nunca vê, nem na primeira renderização, os dados do anterior', () => {
    const seen: (string | undefined)[] = []
    signedIn('despacho-a')
    const { rerender } = render(tree((v) => seen.push(v)))
    expect(screen.getByText('viagens da transportadora A')).toBeInTheDocument()

    seen.length = 0
    signedIn('despacho-b')
    rerender(tree((v) => seen.push(v)))

    expect(seen).not.toContain('viagens da transportadora A')
    expect(screen.getByText('sem dados')).toBeInTheDocument()
  })

  // @req TEN-031
  it('descarta o cache quando a sessão termina', () => {
    signedIn('despacho-a')
    const { rerender } = render(tree(() => {}))

    signedIn(undefined)
    rerender(tree(() => {}))

    expect(client.getQueryData(['trips'])).toBeUndefined()
  })

  // @req TEN-031
  it('descarta o cache ao clicar em Sair, antes de ir ao Keycloak', async () => {
    signoutRedirect.mockImplementation(() => {
      expect(client.getQueryData(['trips'])).toBeUndefined()
      return Promise.resolve()
    })
    signedIn('despacho-a')
    render(tree(() => {}))

    await userEvent.click(screen.getByRole('button', { name: 'Sair' }))

    expect(signoutRedirect).toHaveBeenCalledOnce()
  })

  it('mantém o cache enquanto o usuário é o mesmo', () => {
    signedIn('despacho-a')
    const { rerender } = render(tree(() => {}))
    rerender(tree(() => {}))

    expect(client.getQueryData(['trips'])).toBe('viagens da transportadora A')
  })
})
